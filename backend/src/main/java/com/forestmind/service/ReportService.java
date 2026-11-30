package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.ai.LlmResult;
import com.forestmind.ai.PromptTemplates;
import com.forestmind.common.BizException;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** M6 成果生成：周报 / 复盘 / 汇报提纲，流式输出 + [R编号] 引用校验 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportService {
    private static final Pattern CITE = Pattern.compile("\\[R(\\d+)]");
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final ReportMapper reportMapper;
    private final ReportCitationMapper citationMapper;
    private final NoteRecordMapper recordMapper;
    private final RecordEntityRelMapper recordEntityMapper;
    private final KgEntityMapper entityMapper;
    private final RecordRelationMapper relationMapper;
    private final ProjectService projectService;
    private final AiGateway ai;
    private final ConfigService config;
    @Qualifier("reportExecutor")
    private final Executor reportExecutor;

    /** F6.1 + F6.4：创建成果并以 SSE 流式返回生成过程 */
    public SseEmitter generate(Long projectId, Dtos.ReportReq req) {
        Project p = projectService.ownWritable(projectId);
        Long uid = SecurityUtils.uid();
        if (!PromptTemplates.TYPE_NAME.containsKey(req.reportType())) throw new BizException("成果类型不合法");
        if (req.rangeEnd().isBefore(req.rangeStart())) throw new BizException("结束日期不能早于开始日期");
        List<NoteRecord> inRange = recordsInRange(projectId, req.rangeStart(), req.rangeEnd());
        if (inRange.isEmpty())
            throw new BizException("所选时间范围（" + req.rangeStart() + " ~ " + req.rangeEnd() + "）内没有记录，请调整时间范围或先记几笔");

        Report rep = new Report();
        rep.setProjectId(projectId); rep.setUserId(uid); rep.setReportType(req.reportType());
        rep.setTitle(req.title() == null || req.title().isBlank()
                ? p.getName() + " " + PromptTemplates.TYPE_NAME.get(req.reportType()) + "（" + req.rangeStart() + " ~ " + req.rangeEnd() + "）"
                : req.title());
        rep.setRangeStart(req.rangeStart()); rep.setRangeEnd(req.rangeEnd());
        rep.setGraphVersionNo(p.getCurrentVersion()); rep.setStatus("GENERATING"); rep.setContent("");
        reportMapper.insert(rep);

        SseEmitter emitter = new SseEmitter(300_000L);
        reportExecutor.execute(() -> {
            try {
                send(emitter, "meta", Map.of("reportId", rep.getId(), "title", rep.getTitle(), "labels", labels(inRange)));
                String content = run(p, rep, uid, delta -> send(emitter, "delta", Map.of("t", delta)));
                send(emitter, "done", Map.of("reportId", rep.getId(), "content", content));
                emitter.complete();
            } catch (Exception e) {
                log.warn("成果生成失败", e);
                markFailed(rep, e);
                send(emitter, "error", e.getMessage() == null ? "生成失败" : e.getMessage());
                emitter.complete();
            }
        });
        return emitter;
    }

    private void markFailed(Report rep, Exception e) {
        rep.setStatus("FAILED");
        rep.setErrorMsg(cut(e.getMessage() == null ? "生成失败" : e.getMessage(), 490));
        reportMapper.updateById(rep);
    }

    /** 失败或内容为空时重新生成（后台执行，前端轮询状态） */
    public void regenerate(Long id) {
        Report rep = own(id);
        Project p = projectService.ownWritable(rep.getProjectId());
        if ("GENERATING".equals(rep.getStatus()) && rep.getUpdatedAt() != null && rep.getUpdatedAt().isAfter(java.time.LocalDateTime.now().minusMinutes(5)))
            throw new BizException("正在生成中，请稍候");
        if (recordsInRange(p.getId(), rep.getRangeStart(), rep.getRangeEnd()).isEmpty())
            throw new BizException("所选时间范围内没有记录");
        Long uid = SecurityUtils.uid();
        rep.setStatus("GENERATING"); rep.setErrorMsg(null); rep.setContent("");
        rep.setGraphVersionNo(p.getCurrentVersion());
        reportMapper.updateById(rep);
        reportExecutor.execute(() -> {
            try { run(p, rep, uid, d -> {}); } catch (Exception e) { log.warn("成果重新生成失败", e); markFailed(rep, e); }
        });
    }

    private List<NoteRecord> recordsInRange(Long projectId, java.time.LocalDate start, java.time.LocalDate end) {
        return recordMapper.selectList(new LambdaQueryWrapper<NoteRecord>()
                .eq(NoteRecord::getProjectId, projectId)
                .ge(NoteRecord::getOccurredAt, start.atStartOfDay())
                .le(NoteRecord::getOccurredAt, end.atTime(LocalTime.MAX))
                .orderByAsc(NoteRecord::getOccurredAt));
    }

    /** 记录内部 id → 显示编号 #n（正文里存 [R内部id]，显示时换成项目内编号） */
    private static Map<String, Object> labels(List<NoteRecord> recs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (NoteRecord r : recs) m.put(String.valueOf(r.getId()), Map.of("seqNo", r.getSeqNo() == null ? r.getId() : r.getSeqNo(), "title", RecordService.displayTitle(r)));
        return m;
    }

    /** 同步生成（演示数据初始化用） */
    public Report generateSync(Long uid, Project p, String type, java.time.LocalDate start, java.time.LocalDate end) {
        Report rep = new Report();
        rep.setProjectId(p.getId()); rep.setUserId(uid); rep.setReportType(type);
        rep.setTitle(p.getName() + " " + PromptTemplates.TYPE_NAME.get(type) + "（" + start + " ~ " + end + "）");
        rep.setRangeStart(start); rep.setRangeEnd(end); rep.setGraphVersionNo(p.getCurrentVersion());
        rep.setStatus("GENERATING"); rep.setContent("");
        reportMapper.insert(rep);
        run(p, rep, uid, d -> {});
        return reportMapper.selectById(rep.getId());
    }

    /** 关系存储方向是“较早 → 较晚”，写进 Prompt 时用“较晚的记录 + 动词 + 较早的记录”，模型更好理解 */
    private static final Map<String, String> REL_VERB = Map.of("CONTINUE", "延续了", "BASIS", "依据", "REVISE", "修正了",
            "CONTRAST", "对比了", "BRANCH", "分支自");

    private String run(Project p, Report rep, Long uid, java.util.function.Consumer<String> onDelta) {
        List<NoteRecord> recs = recordsInRange(p.getId(), rep.getRangeStart(), rep.getRangeEnd());
        Set<Long> ids = recs.stream().map(NoteRecord::getId).collect(Collectors.toSet());
        Map<Long, List<String>> ents = entityNames(ids);
        List<RecordRelation> rels = ids.isEmpty() ? List.of() : relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, p.getId()).eq(RecordRelation::getStatus, "ACTIVE")
                .in(RecordRelation::getSourceRecordId, ids));
        rels = rels.stream().filter(r -> ids.contains(r.getTargetRecordId())).toList();

        String recText = recs.stream().map(r -> "R" + r.getId() + " [" + r.getOccurredAt().format(FMT) + "][" + r.getRecordType() + "] "
                + cut(r.getContent(), 400) + "（实体：" + String.join("、", ents.getOrDefault(r.getId(), List.of())) + "）")
                .collect(Collectors.joining("\n"));
        String relText = rels.isEmpty() ? "（无）" : rels.stream().map(r -> "R" + r.getTargetRecordId() + " " + REL_VERB.getOrDefault(r.getRelationType(), "关联") + " R" + r.getSourceRecordId())
                .collect(Collectors.joining("\n"));
        String prompt = PromptTemplates.fill(config.get("prompt.report"), Map.of(
                "projectName", p.getName(), "reportTypeName", PromptTemplates.TYPE_NAME.get(rep.getReportType()),
                "rangeStart", rep.getRangeStart(), "rangeEnd", rep.getRangeEnd(), "goal", p.getGoal() == null ? "" : p.getGoal(),
                "records", recText.isEmpty() ? "（无记录）" : recText, "relations", relText,
                "typeHint", PromptTemplates.TYPE_HINT.get(rep.getReportType())));
        Map<String, Object> data = new HashMap<>();
        data.put("projectName", p.getName()); data.put("goal", p.getGoal()); data.put("reportType", rep.getReportType());
        data.put("rangeStart", rep.getRangeStart().toString()); data.put("rangeEnd", rep.getRangeEnd().toString());
        data.put("records", recs.stream().map(r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", r.getId()); m.put("type", r.getRecordType()); m.put("occurredAt", r.getOccurredAt().toString());
            m.put("summary", r.getSummary() == null ? cut(r.getContent(), 60) : r.getSummary());
            m.put("content", r.getContent()); m.put("entities", ents.getOrDefault(r.getId(), List.of()));
            return m;
        }).toList());
        data.put("relations", rels.stream().map(r -> Map.of("source", r.getTargetRecordId(), "target", r.getSourceRecordId(), // 给模型的语义：较晚的记录（source）对较早的（target）
                "type", r.getRelationType())).toList());

        LlmResult res = ai.stream(uid, p.getId(), "REPORT", rep.getId(), AiGateway.request("REPORT", prompt, false, data), onDelta);
        if (res.content() == null || res.content().isBlank())
            throw new IllegalStateException("模型没有返回内容（可能是网络中断或模型超时），请点“重新生成”再试一次");
        String content = saveWithCitations(rep, res.content(), recs);
        rep.setStatus("DONE"); rep.setErrorMsg(null);
        reportMapper.updateById(rep);
        return content;
    }

    /**
     * F6.2 结论溯源（Algorithm 3）：扫描 [R编号]，只保留本次输入范围内真实存在的记录，
     * 非法编号从正文删除；合法引用按段落写入 report_citation，并为每条引用挑出最相近的原文句子用于跳转高亮。
     */
    private String saveWithCitations(Report rep, String content, List<NoteRecord> allowed) {
        Map<Long, NoteRecord> byId = allowed.stream().collect(Collectors.toMap(NoteRecord::getId, r -> r));
        citationMapper.delete(new LambdaQueryWrapper<ReportCitation>().eq(ReportCitation::getReportId, rep.getId()));
        String[] paras = content.split("\n");
        StringBuilder out = new StringBuilder();
        int paraIdx = 0;
        for (int i = 0; i < paras.length; i++) {
            String line = paras[i];
            Matcher m = CITE.matcher(line);
            StringBuilder sb = new StringBuilder();
            Set<Long> seen = new HashSet<>();
            while (m.find()) {
                Long rid = Long.valueOf(m.group(1));
                NoteRecord r = byId.get(rid);
                if (r == null) { m.appendReplacement(sb, ""); continue; }
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group()));
                if (seen.add(rid)) {
                    ReportCitation c = new ReportCitation();
                    c.setReportId(rep.getId()); c.setRecordId(rid); c.setParagraphIndex(paraIdx);
                    c.setQuote(cut(bestSentence(r.getContent(), line), 490));
                    citationMapper.insert(c);
                }
            }
            m.appendTail(sb);
            out.append(sb);
            if (i < paras.length - 1) out.append("\n");
            if (!line.isBlank()) paraIdx++;
        }
        rep.setContent(out.toString());
        return rep.getContent();
    }

    /** 在原文中找与成果段落字符二元组重合最多的句子 */
    static String bestSentence(String content, String para) {
        String[] ss = content.split("(?<=[。！？!?\\n])");
        Set<String> pg = grams(para);
        String best = ss.length > 0 ? ss[0] : content;
        int bestScore = -1;
        for (String s : ss) {
            if (s.isBlank()) continue;
            Set<String> g = grams(s); g.retainAll(pg);
            if (g.size() > bestScore) { bestScore = g.size(); best = s; }
        }
        return best.trim();
    }

    private static Set<String> grams(String s) {
        String t = s.replaceAll("[\\s\\p{Punct}，。！？、；：“”（）\\[\\]R0-9]+", "");
        Set<String> g = new HashSet<>();
        for (int i = 0; i + 2 <= t.length(); i++) g.add(t.substring(i, i + 2));
        return g;
    }

    private Map<Long, List<String>> entityNames(Set<Long> ids) {
        Map<Long, List<String>> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        List<RecordEntityRel> res = recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().in(RecordEntityRel::getRecordId, ids));
        if (res.isEmpty()) return out;
        Map<Long, String> names = entityMapper.selectBatchIds(res.stream().map(RecordEntityRel::getEntityId).distinct().toList())
                .stream().collect(Collectors.toMap(KgEntity::getId, KgEntity::getName));
        for (RecordEntityRel re : res)
            if (names.containsKey(re.getEntityId())) out.computeIfAbsent(re.getRecordId(), k -> new ArrayList<>()).add(names.get(re.getEntityId()));
        return out;
    }

    private void send(SseEmitter e, String name, Object data) {
        try { e.send(SseEmitter.event().name(name).data(data)); } catch (Exception ignored) { }
    }

    // ---------- F6.3 成果列表与编辑 ----------
    public Report own(Long id) {
        Report r = reportMapper.selectById(id);
        if (r == null) throw BizException.notFound("成果");
        if (!r.getUserId().equals(SecurityUtils.uid())) throw BizException.forbidden();
        return r;
    }

    public List<Report> list(Long projectId) {
        projectService.own(projectId);
        return reportMapper.selectList(new LambdaQueryWrapper<Report>().eq(Report::getProjectId, projectId)
                .select(Report::getId, Report::getProjectId, Report::getReportType, Report::getTitle, Report::getRangeStart,
                        Report::getRangeEnd, Report::getStatus, Report::getGraphVersionNo, Report::getCreatedAt, Report::getUpdatedAt, Report::getUserId)
                .orderByDesc(Report::getCreatedAt));
    }

    public Map<String, Object> detail(Long id) {
        Report r = own(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("report", r);
        List<ReportCitation> cs = citationMapper.selectList(new LambdaQueryWrapper<ReportCitation>().eq(ReportCitation::getReportId, id));
        m.put("citations", cs);
        Set<Long> rids = cs.stream().map(ReportCitation::getRecordId).collect(Collectors.toSet());
        Map<Long, Object> recs = new HashMap<>();
        if (!rids.isEmpty()) for (NoteRecord nr : recordMapper.selectBatchIds(rids))
            recs.put(nr.getId(), Map.of("id", nr.getId(), "summary", nr.getSummary() == null ? "" : nr.getSummary(),
                    "occurredAt", nr.getOccurredAt(), "recordType", nr.getRecordType(),
                    "seqNo", nr.getSeqNo() == null ? nr.getId() : nr.getSeqNo(), "title", RecordService.displayTitle(nr)));
        m.put("records", recs);
        return m;
    }

    public void update(Long id, Dtos.ReportUpdateReq req) {
        Report r = own(id);
        if (req.title() != null && !req.title().isBlank()) r.setTitle(req.title());
        if (req.content() != null) {
            // 重新校验引用：允许引用该项目时间范围内的记录
            List<NoteRecord> allowed = recordMapper.selectList(new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, r.getProjectId()));
            saveWithCitations(r, req.content(), allowed);
        }
        reportMapper.updateById(r);
    }

    public void delete(Long id) {
        own(id);
        citationMapper.delete(new LambdaQueryWrapper<ReportCitation>().eq(ReportCitation::getReportId, id));
        reportMapper.deleteById(id);
    }

    static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }
}
