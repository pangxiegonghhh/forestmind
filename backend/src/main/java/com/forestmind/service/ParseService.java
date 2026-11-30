package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.forestmind.ai.LlmResult;
import com.forestmind.ai.PromptTemplates;
import com.forestmind.common.Json;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.ws.NotifyHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * AI 解析 Agent（M4）：信息提取 → 实体归并 → 关联判断 → 置信度分流 → 写入脉络版本。
 * 解析失败只把记录标为 FAILED，原始记录不受影响。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ParseService {
    private static final int MAX_RETRY = 3;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String[] TAG_COLORS = {"#2f855a", "#3182ce", "#d69e2e", "#805ad5", "#dd6b20", "#319795", "#e53e3e", "#718096"};

    private final AiGateway ai;
    private final FileService fileService;
    private final ConfigService config;
    private final VersionService versionService;
    private final NoteRecordMapper recordMapper;
    private final ProjectMapper projectMapper;
    private final KgEntityMapper entityMapper;
    private final RecordEntityRelMapper recordEntityMapper;
    private final RecordRelationMapper relationMapper;
    private final RecordAttachmentMapper attachmentMapper;
    private final TagMapper tagMapper;
    private final RecordTagMapper recordTagMapper;
    private final NotifyHandler notify;
    private final TransactionTemplate tx;
    private final RecordHistoryMapper historyMapper;

    /** F4.1 异步解析：记录保存后调用，不阻塞用户 */
    @Async("parseExecutor")
    public void parseAsync(Long recordId) { parse(recordId); }

    /** 同步执行解析（含自动重试，最多 3 次） */
    public void parse(Long recordId) {
        NoteRecord r = recordMapper.selectById(recordId);
        if (r == null) return;
        setStatus(r, "PARSING", null);
        Exception last = null;
        for (int attempt = 1; attempt <= MAX_RETRY; attempt++) {
            try {
                runPipeline(recordId);
                return;
            } catch (Exception e) {
                last = e;
                log.warn("记录 R{} 第 {} 次解析失败: {}", recordId, attempt, e.getMessage());
                recordMapper.update(null, new LambdaUpdateWrapper<NoteRecord>().eq(NoteRecord::getId, recordId)
                        .setSql("retry_count = retry_count + 1"));
                if (e instanceof com.forestmind.common.BizException be && be.getCode() == 429) break; // 配额用尽不再重试
                try { Thread.sleep(500L * attempt); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
        }
        r = recordMapper.selectById(recordId);
        setStatus(r, "FAILED", last == null ? null : last.getMessage());
    }

    private void setStatus(NoteRecord r, String status, String error) {
        recordMapper.update(null, new LambdaUpdateWrapper<NoteRecord>().eq(NoteRecord::getId, r.getId()).set(NoteRecord::getParseStatus, status));
        Map<String, Object> m = new HashMap<>();
        m.put("recordId", r.getId()); m.put("projectId", r.getProjectId()); m.put("status", status); m.put("label", label(r));
        if (error != null) m.put("error", error);
        notify.send(r.getUserId(), "PARSE_STATUS", m);
    }

    private void runPipeline(Long recordId) {
        NoteRecord r = recordMapper.selectById(recordId);
        Project p = projectMapper.selectById(r.getProjectId());

        // ---------- 1. 信息提取（F4.2） ----------
        List<KgEntity> known = entityMapper.selectList(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, p.getId()));
        List<RecordAttachment> atts = attachmentMapper.selectList(new LambdaQueryWrapper<RecordAttachment>().eq(RecordAttachment::getRecordId, recordId));
        fileService.enrichWithOcr(r.getUserId(), p.getId(), recordId, atts); // 图片、扫描件交给 DeepSeek 文件解析
        String attachText = atts.stream().filter(a -> a.getExtractedText() != null && !a.getExtractedText().isBlank())
                .map(a -> "附件 " + a.getFileName() + " 的内容：\n" + cut(a.getExtractedText(), 3000))
                .collect(Collectors.joining("\n"));
        String prompt = PromptTemplates.fill(config.get("prompt.extract"), Map.of(
                "projectName", p.getName(), "goal", nz(p.getGoal()), "background", nz(p.getBackground()),
                "knownEntities", known.stream().map(KgEntity::getName).limit(60).collect(Collectors.joining("、")),
                "recordType", r.getRecordType(), "occurredAt", r.getOccurredAt().format(FMT),
                "content", r.getContent(), "attachments", attachText));
        Map<String, Object> data = new HashMap<>();
        data.put("content", r.getContent() + "\n" + attachText);
        data.put("recordType", r.getRecordType());
        data.put("knownEntities", known.stream().map(e -> Map.of("name", e.getName(), "type", e.getEntityType(),
                "aliases", GraphService.aliases(e))).toList());
        LlmResult ex = ai.call(r.getUserId(), p.getId(), "EXTRACT", recordId, AiGateway.request("EXTRACT", prompt, true, data));
        JsonNode extracted = parseJson(ex.content());

        // ---------- 2~5 在一个事务中完成 ----------
        tx.executeWithoutResult(status -> {
            VersionService.ChangeSet cs = new VersionService.ChangeSet();
            clearAiResults(r, cs);

            // 2. 实体归并（F4.3，Algorithm 1）
            Map<String, KgEntity> index = new HashMap<>();
            for (KgEntity e : entityMapper.selectList(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, p.getId()))) {
                index.put(norm(e.getName()), e);
                for (String a : GraphService.aliases(e)) index.putIfAbsent(norm(a), e);
            }
            List<String> entityNames = new ArrayList<>();
            Set<Long> linked = new HashSet<>();
            List<JsonNode> items = new ArrayList<>();
            extracted.path("events").forEach(n -> items.add(((com.fasterxml.jackson.databind.node.ObjectNode) n.deepCopy()).put("type", "EVENT")));
            extracted.path("objects").forEach(items::add);
            for (JsonNode n : items) {
                String name = n.path("name").asText("").trim();
                if (name.isEmpty() || name.length() > 100) continue;
                String type = normType(n.path("type").asText("OBJECT"));
                KgEntity e = index.get(norm(name));
                if (e == null) {
                    e = new KgEntity();
                    e.setProjectId(p.getId()); e.setName(name); e.setEntityType(type);
                    e.setAliases("[]"); e.setDescription(cut(n.path("description").asText(""), 480)); e.setMentionCount(0);
                    entityMapper.insert(e);
                    cs.add("ENTITY", e.getId(), "ADD", null, e);
                    index.put(norm(name), e);
                }
                if (!linked.add(e.getId())) continue;
                RecordEntityRel re = new RecordEntityRel();
                re.setRecordId(recordId); re.setEntityId(e.getId()); re.setSource("AI");
                re.setRole(cut(n.path("role").asText("EVENT".equals(type) ? "事件" : "提及"), 50));
                recordEntityMapper.insert(re);
                cs.add("RECORD_ENTITY", re.getId(), "ADD", null, re);
                entityNames.add(e.getName());
            }

            // 3. 标签
            int i = 0;
            for (JsonNode t : extracted.path("tags")) {
                String name = cut(t.asText("").trim(), 50);
                if (name.isEmpty() || i++ >= 4) continue;
                Tag tag = tagMapper.selectOne(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, p.getId()).eq(Tag::getName, name));
                if (tag == null) {
                    tag = new Tag();
                    tag.setProjectId(p.getId()); tag.setName(name);
                    long c = tagMapper.selectCount(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, p.getId()));
                    tag.setColor(TAG_COLORS[(int) (c % TAG_COLORS.length)]);
                    tagMapper.insert(tag);
                }
                if (recordTagMapper.selectCount(new LambdaQueryWrapper<RecordTag>().eq(RecordTag::getRecordId, recordId).eq(RecordTag::getTagId, tag.getId())) == 0) {
                    RecordTag rt = new RecordTag();
                    rt.setRecordId(recordId); rt.setTagId(tag.getId()); rt.setSource("AI");
                    recordTagMapper.insert(rt);
                }
            }

            // 4. 关联判断（F4.4）：最近 N 条 + 共享实体的历史记录作为候选
            List<NoteRecord> cands = candidates(r, new ArrayList<>(linked));
            int relCount = 0, pendingCount = 0;
            String relateRaw = null;
            if (!cands.isEmpty()) {
                Map<Long, List<String>> candEntities = entityNamesOf(cands.stream().map(NoteRecord::getId).toList());
                String candText = cands.stream().map(c -> "R" + c.getId() + " [" + c.getOccurredAt().format(FMT) + "] "
                        + (c.getSummary() == null ? cut(c.getContent(), 80) : c.getSummary())
                        + "；实体：" + String.join("、", candEntities.getOrDefault(c.getId(), List.of()))).collect(Collectors.joining("\n"));
                String rp = PromptTemplates.fill(config.get("prompt.relate"), Map.of("goal", nz(p.getGoal()),
                        "recordId", recordId, "occurredAt", r.getOccurredAt().format(FMT), "content", r.getContent(), "candidates", candText));
                Long latestId = cands.stream().max(Comparator.comparing(NoteRecord::getOccurredAt)).map(NoteRecord::getId).orElse(null);
                Map<String, Object> rd = new HashMap<>();
                rd.put("record", Map.of("id", recordId, "content", r.getContent(), "entities", entityNames));
                rd.put("candidates", cands.stream().map(c -> Map.<String, Object>of("id", c.getId(), "content", c.getContent(),
                        "entities", candEntities.getOrDefault(c.getId(), List.of()), "latest", c.getId().equals(latestId))).toList());
                LlmResult rr = ai.call(r.getUserId(), p.getId(), "RELATE", recordId, AiGateway.request("RELATE", rp, true, rd));
                relateRaw = rr.content();
                JsonNode rels = parseJson(rr.content()).path("relations");

                // 5. 置信度分流（F4.5，Algorithm 2）
                double auto = config.getDouble("ai.confidence.auto", 0.8);
                double pend = config.getDouble("ai.confidence.pending", 0.5);
                Set<Long> candIds = cands.stream().map(NoteRecord::getId).collect(Collectors.toSet());
                Map<Long, NoteRecord> candById = cands.stream().collect(Collectors.toMap(NoteRecord::getId, c -> c));
                Set<Long> done = new HashSet<>();
                for (JsonNode n : rels) {
                    Long target = parseRid(n.path("target").asText(""));
                    String type = n.path("type").asText("").toUpperCase(Locale.ROOT);
                    double conf = n.path("confidence").asDouble(0);
                    if (target == null || !candIds.contains(target) || !done.add(target)) continue; // 只接受候选内的编号
                    if (!GraphService.RELATION_TYPES.contains(type) || conf < pend) continue;
                    RecordRelation rel = new RecordRelation();
                    rel.setProjectId(p.getId()); rel.setOriginRecordId(recordId);
                    GraphService.orient(rel, r, candById.get(target)); // 统一为旧记录 → 新记录
                    rel.setRelationType(type);
                    rel.setConfidence(BigDecimal.valueOf(Math.min(1, conf)).setScale(2, RoundingMode.HALF_UP));
                    rel.setReason(cut(n.path("reason").asText(""), 480));
                    rel.setStatus(conf >= auto ? "ACTIVE" : "PENDING");
                    rel.setSource("AI");
                    relationMapper.insert(rel);
                    cs.add("RELATION", rel.getId(), "ADD", null, rel);
                    relCount++;
                    if ("PENDING".equals(rel.getStatus())) pendingCount++;
                }
            }

            // 6. 保存解析结果，生成脉络版本（F5.6）
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("extract", extracted);
            if (relateRaw != null) raw.put("relate", safeTree(relateRaw));
            raw.put("model", ex.model());
            String summary = cut(extracted.path("summary").asText(""), 490);
            String title = extracted.path("title").asText("").trim();
            if (title.isEmpty()) title = com.forestmind.ai.MockLlmClient.shortTitle(summary);
            LambdaUpdateWrapper<NoteRecord> uw = new LambdaUpdateWrapper<NoteRecord>().eq(NoteRecord::getId, recordId);
            NoteRecord cur = recordMapper.selectById(recordId);
            if (cur.getTitle() == null || cur.getTitle().isBlank()) uw.set(NoteRecord::getTitle, cut(title, 30)); // 用户起过标题就不覆盖
            recordMapper.update(null, uw
                    .set(NoteRecord::getSummary, summary)
                    .set(NoteRecord::getParseResult, Json.str(raw))
                    .set(NoteRecord::getParseStatus, "DONE"));
            versionService.commit(p.getId(), "AI_PARSE", recordId, r.getUserId(),
                    "解析 " + label(r) + "：" + linked.size() + " 个实体，" + relCount + " 条关系（" + pendingCount + " 条待确认）", cs);

            Map<String, Object> msg = new HashMap<>();
            msg.put("recordId", recordId); msg.put("projectId", p.getId()); msg.put("status", "DONE"); msg.put("label", label(cur));
            msg.put("entityCount", linked.size()); msg.put("relationCount", relCount); msg.put("pendingCount", pendingCount);
            final Long uid = r.getUserId();
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { notify.send(uid, "PARSE_STATUS", msg); }
                    });
        });
    }

    static String label(NoteRecord r) { return "#" + (r.getSeqNo() == null ? r.getId() : r.getSeqNo()); }

    /**
     * 用户修正 AI 提取结果：摘要、短标题、实体、标签整体替换；实体仍走归并（同名复用），
     * 变更写入脉络版本（可回滚），并在记录的编辑历史里留一条“修正 AI 提取结果”。
     */
    public void applyUserEdit(NoteRecord r, Long uid, com.forestmind.dto.Dtos.ExtractionReq req) {
        tx.executeWithoutResult(status -> {
            VersionService.ChangeSet cs = new VersionService.ChangeSet();
            // 1. 实体：撤掉 AI / 上次修正的关联，按新列表重建
            for (RecordEntityRel re : recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>()
                    .eq(RecordEntityRel::getRecordId, r.getId()).in(RecordEntityRel::getSource, List.of("AI", "EDIT")))) {
                recordEntityMapper.deleteById(re.getId());
                cs.add("RECORD_ENTITY", re.getId(), "DELETE", re, null);
            }
            Map<String, KgEntity> index = new HashMap<>();
            for (KgEntity e : entityMapper.selectList(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, r.getProjectId()))) {
                index.put(norm(e.getName()), e);
                for (String a : GraphService.aliases(e)) index.putIfAbsent(norm(a), e);
            }
            Set<Long> linked = new HashSet<>();
            for (RecordEntityRel re : recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().eq(RecordEntityRel::getRecordId, r.getId())))
                linked.add(re.getEntityId());
            List<String> names = new ArrayList<>();
            if (req.entities() != null) for (var it : req.entities()) {
                String name = it.name() == null ? "" : it.name().trim();
                if (name.isEmpty() || name.length() > 100) continue;
                String type = normType(it.type());
                KgEntity e = index.get(norm(name));
                if (e == null) {
                    e = new KgEntity();
                    e.setProjectId(r.getProjectId()); e.setName(name); e.setEntityType(type);
                    e.setAliases("[]"); e.setDescription(""); e.setMentionCount(0);
                    entityMapper.insert(e);
                    cs.add("ENTITY", e.getId(), "ADD", null, e);
                    index.put(norm(name), e);
                }
                if (!linked.add(e.getId())) continue;
                RecordEntityRel re = new RecordEntityRel();
                re.setRecordId(r.getId()); re.setEntityId(e.getId()); re.setSource("EDIT");
                re.setRole(cut(it.role() == null || it.role().isBlank() ? ("EVENT".equals(type) ? "事件" : "提及") : it.role().trim(), 50));
                recordEntityMapper.insert(re);
                cs.add("RECORD_ENTITY", re.getId(), "ADD", null, re);
                names.add(e.getName());
            }
            // 2. 标签：整体替换
            recordTagMapper.delete(new LambdaQueryWrapper<RecordTag>().eq(RecordTag::getRecordId, r.getId()));
            Set<String> seen = new HashSet<>();
            if (req.tags() != null) for (String t : req.tags()) {
                String name = cut(t == null ? "" : t.trim(), 50);
                if (name.isEmpty() || !seen.add(name)) continue;
                Tag tag = tagMapper.selectOne(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, r.getProjectId()).eq(Tag::getName, name));
                if (tag == null) {
                    tag = new Tag(); tag.setProjectId(r.getProjectId()); tag.setName(name);
                    long c = tagMapper.selectCount(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, r.getProjectId()));
                    tag.setColor(TAG_COLORS[(int) (c % TAG_COLORS.length)]);
                    tagMapper.insert(tag);
                }
                RecordTag rt = new RecordTag(); rt.setRecordId(r.getId()); rt.setTagId(tag.getId()); rt.setSource("USER");
                recordTagMapper.insert(rt);
            }
            // 3. 摘要、标题；解析结果里标记“用户已修正”
            com.fasterxml.jackson.databind.node.ObjectNode raw = r.getParseResult() == null
                    ? Json.M.createObjectNode() : (com.fasterxml.jackson.databind.node.ObjectNode) Json.tree(r.getParseResult());
            raw.put("userEdited", true);
            String summary = cut(req.summary() == null ? "" : req.summary().trim(), 490);
            String title = cut(req.title() == null ? "" : req.title().trim(), 30);
            recordMapper.update(null, new LambdaUpdateWrapper<NoteRecord>().eq(NoteRecord::getId, r.getId())
                    .set(NoteRecord::getSummary, summary)
                    .set(NoteRecord::getTitle, title.isEmpty() ? com.forestmind.ai.MockLlmClient.shortTitle(summary) : title)
                    .set(NoteRecord::getParseResult, raw.toString()));
            // 4. 编辑历史
            RecordHistory h = new RecordHistory();
            h.setRecordId(r.getId()); h.setVersion(r.getVersion()); h.setChangeType("AI_EDIT"); h.setEditedBy(uid);
            h.setContent("摘要：" + summary + "\n实体：" + String.join("、", names) + "\n标签：" + String.join("、", seen));
            historyMapper.insert(h);
            versionService.commit(r.getProjectId(), "USER_EDIT", r.getId(), uid, "修正 " + label(r) + " 的 AI 提取结果：" + names.size() + " 个实体", cs);
        });
    }

    /** 重新解析前，撤掉这条记录上一次由 AI 产生的实体关联、关系和标签（用户手工添加的保留） */
    private void clearAiResults(NoteRecord r, VersionService.ChangeSet cs) {
        for (RecordEntityRel re : recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>()
                .eq(RecordEntityRel::getRecordId, r.getId()).in(RecordEntityRel::getSource, List.of("AI", "EDIT")))) {
            recordEntityMapper.deleteById(re.getId());
            cs.add("RECORD_ENTITY", re.getId(), "DELETE", re, null);
        }
        for (RecordRelation rel : relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getOriginRecordId, r.getId()).eq(RecordRelation::getSource, "AI"))) {
            relationMapper.deleteById(rel.getId());
            cs.add("RELATION", rel.getId(), "DELETE", rel, null);
        }
        recordTagMapper.delete(new LambdaQueryWrapper<RecordTag>().eq(RecordTag::getRecordId, r.getId()).eq(RecordTag::getSource, "AI"));
    }

    private List<NoteRecord> candidates(NoteRecord r, List<Long> entityIds) {
        int n = config.getInt("ai.candidate.limit", 8);
        LinkedHashMap<Long, NoteRecord> m = new LinkedHashMap<>();
        for (NoteRecord c : recordMapper.selectList(new LambdaQueryWrapper<NoteRecord>()
                .eq(NoteRecord::getProjectId, r.getProjectId()).ne(NoteRecord::getId, r.getId())
                .le(NoteRecord::getOccurredAt, r.getOccurredAt())
                .orderByDesc(NoteRecord::getOccurredAt).last("LIMIT " + n))) m.put(c.getId(), c);
        if (!entityIds.isEmpty()) {
            for (NoteRecord c : recordMapper.findBySharedEntities(r.getProjectId(), r.getId(), r.getOccurredAt(), entityIds, n))
                m.putIfAbsent(c.getId(), c);
        }
        return new ArrayList<>(m.values());
    }

    private Map<Long, List<String>> entityNamesOf(List<Long> recordIds) {
        Map<Long, List<String>> out = new HashMap<>();
        if (recordIds.isEmpty()) return out;
        List<RecordEntityRel> res = recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().in(RecordEntityRel::getRecordId, recordIds));
        if (res.isEmpty()) return out;
        Map<Long, String> names = entityMapper.selectBatchIds(res.stream().map(RecordEntityRel::getEntityId).distinct().toList())
                .stream().collect(Collectors.toMap(KgEntity::getId, KgEntity::getName));
        for (RecordEntityRel re : res)
            if (names.containsKey(re.getEntityId())) out.computeIfAbsent(re.getRecordId(), k -> new ArrayList<>()).add(names.get(re.getEntityId()));
        return out;
    }

    /** JSON 容错：去掉 ```json 包裹，截取第一个 { 到最后一个 } */
    static JsonNode parseJson(String s) {
        String t = s == null ? "" : s.trim();
        t = t.replaceAll("^```(json)?", "").replaceAll("```$", "").trim();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) throw new IllegalStateException("模型输出不是 JSON：" + cut(s, 100));
        return Json.tree(t.substring(a, b + 1));
    }

    private static Object safeTree(String s) {
        try { return parseJson(s); } catch (Exception e) { return s; }
    }

    private static Long parseRid(String s) {
        String d = s.replaceAll("[^0-9]", "");
        return d.isEmpty() ? null : Long.valueOf(d);
    }

    private static String normType(String t) {
        String u = t == null ? "" : t.toUpperCase(Locale.ROOT);
        return List.of("EVENT", "OBJECT", "PERSON", "CONCEPT").contains(u) ? u : "OBJECT";
    }

    static String norm(String s) { return s.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-]+", ""); }
    static String nz(String s) { return s == null ? "" : s; }
    static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }
}
