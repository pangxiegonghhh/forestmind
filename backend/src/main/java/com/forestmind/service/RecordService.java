package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.forestmind.common.BizException;
import com.forestmind.common.Json;
import com.forestmind.common.PageResult;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** M3 记录输入：文字记录、附件、历史版本、列表与详情 */
@Service
@RequiredArgsConstructor
public class RecordService {
    public static final List<String> TYPES = List.of("DONE", "READ", "THOUGHT", "CHANGE");
    private final NoteRecordMapper recordMapper;
    private final RecordHistoryMapper historyMapper;
    private final RecordAttachmentMapper attachmentMapper;
    private final RecordTagMapper recordTagMapper;
    private final TagMapper tagMapper;
    private final RecordEntityRelMapper recordEntityMapper;
    private final KgEntityMapper entityMapper;
    private final RecordRelationMapper relationMapper;
    private final ProjectService projectService;
    private final GraphService graphService;
    private final VersionService versionService;
    private final ParseService parseService;
    private final AiCallLogMapper aiLogMapper;
    private final ConfigService configService;

    public NoteRecord own(Long id) {
        NoteRecord r = recordMapper.selectById(id);
        if (r == null) throw BizException.notFound("记录");
        if (!r.getUserId().equals(SecurityUtils.uid())) throw BizException.forbidden();
        return r;
    }

    /** F3.1 新建记录：保存后在事务提交后异步解析 */
    @Transactional
    public NoteRecord create(Long projectId, Dtos.RecordReq req) {
        projectService.ownWritable(projectId);
        Long uid = SecurityUtils.uid();
        return createFor(uid, projectId, req, true);
    }

    /** 演示数据初始化也复用这里（不走登录上下文） */
    public NoteRecord createFor(Long uid, Long projectId, Dtos.RecordReq req, boolean async) {
        if (!TYPES.contains(req.recordType())) throw new BizException("记录类型不合法");
        NoteRecord r = new NoteRecord();
        r.setProjectId(projectId); r.setUserId(uid); r.setRecordType(req.recordType());
        r.setContent(req.content()); r.setOccurredAt(req.occurredAt() == null ? LocalDateTime.now() : req.occurredAt());
        r.setParseStatus("PENDING"); r.setRetryCount(0); r.setVersion(1);
        if (req.title() != null && !req.title().isBlank()) r.setTitle(GraphService.cut(req.title().trim(), 30));
        synchronized (RecordService.class) { // 项目内编号 #1 #2 …（单机部署，用锁避免并发重号）
            r.setSeqNo(recordMapper.nextSeq(projectId));
            recordMapper.insert(r);
        }
        bindAttachments(uid, r.getId(), req.attachmentIds());
        userTags(projectId, r.getId(), req.tags());
        projectService.touch(projectId);
        if (async) afterCommit(() -> parseService.parseAsync(r.getId()));
        return r;
    }

    private void bindAttachments(Long uid, Long recordId, List<Long> ids) {
        if (ids == null) return;
        for (Long aid : ids) {
            RecordAttachment a = attachmentMapper.selectById(aid);
            if (a != null && a.getUserId().equals(uid) && a.getRecordId() == null) {
                a.setRecordId(recordId);
                attachmentMapper.updateById(a);
            }
        }
    }

    private void userTags(Long projectId, Long recordId, List<String> tags) {
        if (tags == null) return;
        for (String name : tags) {
            if (name == null || name.isBlank()) continue;
            Tag tag = tagMapper.selectOne(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, projectId).eq(Tag::getName, name.trim()));
            if (tag == null) {
                tag = new Tag(); tag.setProjectId(projectId); tag.setName(name.trim()); tag.setColor("#2f855a");
                tagMapper.insert(tag);
            }
            if (recordTagMapper.selectCount(new LambdaQueryWrapper<RecordTag>().eq(RecordTag::getRecordId, recordId).eq(RecordTag::getTagId, tag.getId())) == 0) {
                RecordTag rt = new RecordTag(); rt.setRecordId(recordId); rt.setTagId(tag.getId()); rt.setSource("USER");
                recordTagMapper.insert(rt);
            }
        }
    }

    /** F3.3 编辑记录：旧内容写入 record_history，版本号 +1，然后重新解析 */
    @Transactional
    public NoteRecord update(Long id, Dtos.RecordReq req) {
        NoteRecord r = own(id);
        projectService.ownWritable(r.getProjectId());
        if (!TYPES.contains(req.recordType())) throw new BizException("记录类型不合法");
        boolean contentChanged = !Objects.equals(r.getContent(), req.content());
        if (contentChanged) {
            RecordHistory h = new RecordHistory();
            h.setRecordId(id); h.setVersion(r.getVersion()); h.setContent(r.getContent()); h.setEditedBy(SecurityUtils.uid()); h.setChangeType("CONTENT");
            historyMapper.insert(h);
            r.setVersion(r.getVersion() + 1);
        }
        r.setContent(req.content()); r.setRecordType(req.recordType());
        if (req.title() != null) r.setTitle(req.title().isBlank() ? null : GraphService.cut(req.title().trim(), 30));
        if (req.occurredAt() != null) r.setOccurredAt(req.occurredAt());
        if (contentChanged) { r.setParseStatus("PENDING"); r.setRetryCount(0); }
        recordMapper.updateById(r);
        bindAttachments(r.getUserId(), id, req.attachmentIds());
        userTags(r.getProjectId(), id, req.tags());
        versionService.evictGraphCache(r.getProjectId());
        if (contentChanged) afterCommit(() -> parseService.parseAsync(id));
        return r;
    }

    /** 显示用短标题：用户或 AI 给的标题，没有就取摘要 / 原文开头 */
    public static String displayTitle(NoteRecord r) {
        if (r.getTitle() != null && !r.getTitle().isBlank()) return r.getTitle();
        return com.forestmind.ai.MockLlmClient.shortTitle(r.getSummary() != null && !r.getSummary().isBlank() ? r.getSummary() : r.getContent());
    }

    /** 用户修正 AI 提取结果（摘要、标题、实体、标签） */
    public void updateExtraction(Long id, Dtos.ExtractionReq req) {
        NoteRecord r = own(id);
        projectService.ownWritable(r.getProjectId());
        if (!"DONE".equals(r.getParseStatus())) throw new BizException("解析完成后才能修改提取结果");
        parseService.applyUserEdit(r, SecurityUtils.uid(), req);
        versionService.evictGraphCache(r.getProjectId());
    }

    /** F4.7 手动重新解析 */
    public void reparse(Long id) {
        NoteRecord r = own(id);
        projectService.ownWritable(r.getProjectId());
        recordMapper.update(null, new LambdaUpdateWrapper<NoteRecord>().eq(NoteRecord::getId, id)
                .set(NoteRecord::getParseStatus, "PENDING").set(NoteRecord::getRetryCount, 0));
        parseService.parseAsync(id);
    }

    /** 删除记录：逻辑删除，同时撤掉相关关系和实体关联并记入版本 */
    @Transactional
    public void delete(Long id) {
        NoteRecord r = own(id);
        projectService.ownWritable(r.getProjectId());
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        for (RecordRelation rel : relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .and(w -> w.eq(RecordRelation::getSourceRecordId, id).or().eq(RecordRelation::getTargetRecordId, id)))) {
            relationMapper.deleteById(rel.getId());
            cs.add("RELATION", rel.getId(), "DELETE", rel, null);
        }
        for (RecordEntityRel re : recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().eq(RecordEntityRel::getRecordId, id))) {
            recordEntityMapper.deleteById(re.getId());
            cs.add("RECORD_ENTITY", re.getId(), "DELETE", re, null);
        }
        recordMapper.deleteById(id);
        versionService.commit(r.getProjectId(), "USER_EDIT", id, SecurityUtils.uid(), "删除记录 R" + id, cs);
    }

    /** F3.4 记录列表：按发生时间倒序，支持关键词、标签、类型、解析状态筛选 */
    public PageResult<Map<String, Object>> list(Long projectId, String keyword, String tag, String type, String status,
                                                String order, int page, int size) {
        projectService.own(projectId);
        LambdaQueryWrapper<NoteRecord> q = new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, projectId);
        if (keyword != null && !keyword.isBlank()) q.and(w -> w.like(NoteRecord::getContent, keyword).or().like(NoteRecord::getSummary, keyword));
        if (type != null && !type.isBlank()) q.eq(NoteRecord::getRecordType, type);
        if (status != null && !status.isBlank()) q.eq(NoteRecord::getParseStatus, status);
        if (tag != null && !tag.isBlank()) {
            Tag t = tagMapper.selectOne(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, projectId).eq(Tag::getName, tag));
            if (t == null) return new PageResult<>(0, List.of());
            List<Long> ids = recordTagMapper.selectList(new LambdaQueryWrapper<RecordTag>().eq(RecordTag::getTagId, t.getId()))
                    .stream().map(RecordTag::getRecordId).toList();
            if (ids.isEmpty()) return new PageResult<>(0, List.of());
            q.in(NoteRecord::getId, ids);
        }
        if ("asc".equalsIgnoreCase(order)) q.orderByAsc(NoteRecord::getOccurredAt); else q.orderByDesc(NoteRecord::getOccurredAt);
        Page<NoteRecord> p = recordMapper.selectPage(new Page<>(page, size), q);
        Map<Long, List<String>> tags = graphService.tagsOf(projectId);
        Map<Long, Long> attachCount = new HashMap<>();
        List<Long> ids = p.getRecords().stream().map(NoteRecord::getId).toList();
        if (!ids.isEmpty()) {
            for (RecordAttachment a : attachmentMapper.selectList(new LambdaQueryWrapper<RecordAttachment>().in(RecordAttachment::getRecordId, ids)))
                attachCount.merge(a.getRecordId(), 1L, Long::sum);
        }
        List<Map<String, Object>> rows = p.getRecords().stream().map(r -> {
            Map<String, Object> m = brief(r);
            m.put("tags", tags.getOrDefault(r.getId(), List.of()));
            m.put("attachmentCount", attachCount.getOrDefault(r.getId(), 0L));
            return m;
        }).collect(Collectors.toList());
        return new PageResult<>(p.getTotal(), rows);
    }

    public List<Tag> tags(Long projectId) {
        projectService.own(projectId);
        return tagMapper.selectList(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, projectId).orderByAsc(Tag::getId));
    }

    /** F3.5 记录详情：原文、附件、AI 提取结果、关联记录、历史版本 */
    public Map<String, Object> detail(Long id) {
        NoteRecord r = own(id);
        Map<String, Object> m = brief(r);
        m.put("content", r.getContent());
        m.put("parseResult", r.getParseResult() == null ? null : Json.tree(r.getParseResult()));
        m.put("retryCount", r.getRetryCount());
        m.put("version", r.getVersion());
        m.put("tags", graphService.tagsOf(r.getProjectId()).getOrDefault(id, List.of()));
        m.put("attachments", attachmentMapper.selectList(new LambdaQueryWrapper<RecordAttachment>().eq(RecordAttachment::getRecordId, id)));
        List<RecordEntityRel> res = recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().eq(RecordEntityRel::getRecordId, id));
        List<Map<String, Object>> ents = new ArrayList<>();
        for (RecordEntityRel re : res) {
            KgEntity e = entityMapper.selectById(re.getEntityId());
            if (e == null) continue;
            ents.add(Map.of("id", e.getId(), "name", e.getName(), "entityType", e.getEntityType(),
                    "role", re.getRole() == null ? "" : re.getRole(), "source", re.getSource()));
        }
        m.put("entities", ents);
        m.put("relations", graphService.relationsOfRecord(id));
        m.put("parseInfo", parseInfo(id));
        m.put("history", historyMapper.selectList(new LambdaQueryWrapper<RecordHistory>().eq(RecordHistory::getRecordId, id)
                .orderByDesc(RecordHistory::getVersion)));
        return m;
    }

    private Map<String, Object> brief(NoteRecord r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId()); m.put("projectId", r.getProjectId()); m.put("recordType", r.getRecordType());
        m.put("seqNo", r.getSeqNo()); m.put("title", displayTitle(r));
        m.put("summary", r.getSummary()); m.put("excerpt", GraphService.cut(r.getContent(), 120));
        m.put("occurredAt", r.getOccurredAt()); m.put("parseStatus", r.getParseStatus()); m.put("createdAt", r.getCreatedAt());
        return m;
    }

    private static void afterCommit(Runnable run) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { run.run(); }
            });
        } else run.run();
    }

    /** 最近一次解析用了哪个模型、何时、花了多少：取最后一次 EXTRACT 及其前后同一轮的 OCR / RELATE 调用 */
    private Map<String, Object> parseInfo(Long recordId) {
        List<AiCallLog> logs = aiLogMapper.selectList(new LambdaQueryWrapper<AiCallLog>()
                .eq(AiCallLog::getBizId, recordId).in(AiCallLog::getBizType, List.of("OCR", "EXTRACT", "RELATE"))
                .orderByAsc(AiCallLog::getId));
        int last = -1, prev = -1;
        for (int i = 0; i < logs.size(); i++) if ("EXTRACT".equals(logs.get(i).getBizType())) { prev = last; last = i; }
        if (last < 0) return null;
        List<AiCallLog> run = logs.subList(prev + 1, logs.size());
        AiCallLog ex = logs.get(last);
        java.math.BigDecimal cost = java.math.BigDecimal.ZERO;
        long tokens = 0;
        List<Map<String, Object>> calls = new ArrayList<>();
        for (AiCallLog l : run) {
            if (l.getCost() != null) cost = cost.add(l.getCost());
            tokens += (l.getPromptTokens() == null ? 0 : l.getPromptTokens()) + (l.getCompletionTokens() == null ? 0 : l.getCompletionTokens());
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("bizType", l.getBizType()); c.put("model", l.getModel()); c.put("modelName", modelName(l.getModel()));
            c.put("promptTokens", l.getPromptTokens()); c.put("completionTokens", l.getCompletionTokens());
            c.put("cost", l.getCost()); c.put("success", l.getSuccess()); c.put("latencyMs", l.getLatencyMs()); c.put("createdAt", l.getCreatedAt());
            calls.add(c);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("model", ex.getModel());
        m.put("modelName", modelName(ex.getModel()));
        m.put("mock", ex.getModel() != null && ex.getModel().startsWith("mock"));
        m.put("at", ex.getCreatedAt());
        m.put("cost", cost);
        m.put("tokens", tokens);
        m.put("calls", calls);
        return m;
    }

    private String modelName(String id) {
        if (id == null) return "";
        if (id.startsWith("mock")) return "本地 Mock 模型（演示，不计费）";
        if ("deepseek-ocr".equals(id)) return "DeepSeek 文件解析";
        if (configService.getJson("ai.models") instanceof List<?> list)
            for (Object o : list) if (o instanceof Map<?, ?> mm && id.equals(mm.get("id"))) return String.valueOf(mm.get("name"));
        return id;
    }
}
