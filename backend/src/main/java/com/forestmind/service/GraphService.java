package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.common.BizException;
import com.forestmind.common.Json;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 脉络管理：关系图数据、待确认关系、手动修正、实体重命名与合并 */
@Service
@RequiredArgsConstructor
public class GraphService {
    public static final List<String> RELATION_TYPES = List.of("CONTINUE", "BASIS", "REVISE", "CONTRAST", "BRANCH");
    private final ProjectService projectService;
    private final VersionService versionService;
    private final NoteRecordMapper recordMapper;
    private final KgEntityMapper entityMapper;
    private final RecordEntityRelMapper recordEntityMapper;
    private final RecordRelationMapper relationMapper;
    private final RecordTagMapper recordTagMapper;
    private final TagMapper tagMapper;
    private final StringRedisTemplate redis;

    /** F5.2 关系图数据：节点 = 记录与实体，边 = 记录关系 + 记录提及实体。结果缓存在 Redis graph:{projectId} */
    public Map<String, Object> graph(Long projectId) {
        projectService.own(projectId);
        String key = "graph:" + projectId;
        String cached = redis.opsForValue().get(key);
        if (cached != null) return Json.parse(cached, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});

        List<NoteRecord> records = recordMapper.selectList(new LambdaQueryWrapper<NoteRecord>()
                .eq(NoteRecord::getProjectId, projectId).orderByAsc(NoteRecord::getOccurredAt));
        Set<Long> rids = records.stream().map(NoteRecord::getId).collect(Collectors.toSet());
        Map<Long, List<String>> tags = tagsOf(projectId);
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (NoteRecord r : records) {
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("id", "R" + r.getId()); n.put("kind", "RECORD"); n.put("dbId", r.getId());
            n.put("name", "#" + r.getSeqNo()); n.put("seqNo", r.getSeqNo()); n.put("title", RecordService.displayTitle(r));
            n.put("summary", r.getSummary() == null ? cut(r.getContent(), 40) : r.getSummary());
            n.put("recordType", r.getRecordType()); n.put("occurredAt", r.getOccurredAt()); n.put("parseStatus", r.getParseStatus());
            n.put("tags", tags.getOrDefault(r.getId(), List.of()));
            nodes.add(n);
        }
        List<KgEntity> entities = entityMapper.selectList(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, projectId));
        for (KgEntity e : entities) {
            if (e.getMentionCount() == null || e.getMentionCount() == 0) continue;
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("id", "E" + e.getId()); n.put("kind", "ENTITY"); n.put("dbId", e.getId());
            n.put("name", e.getName()); n.put("entityType", e.getEntityType()); n.put("mentionCount", e.getMentionCount());
            n.put("description", e.getDescription());
            nodes.add(n);
        }
        List<Map<String, Object>> links = new ArrayList<>();
        for (RecordRelation rel : relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, projectId).ne(RecordRelation::getStatus, "REJECTED"))) {
            if (!rids.contains(rel.getSourceRecordId()) || !rids.contains(rel.getTargetRecordId())) continue;
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("id", rel.getId()); l.put("kind", "RELATION");
            l.put("source", "R" + rel.getSourceRecordId()); l.put("target", "R" + rel.getTargetRecordId());
            l.put("relationType", rel.getRelationType()); l.put("status", rel.getStatus());
            l.put("confidence", rel.getConfidence()); l.put("reason", rel.getReason()); l.put("from", rel.getSource());
            links.add(l);
        }
        if (!rids.isEmpty()) {
            for (RecordEntityRel re : recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().in(RecordEntityRel::getRecordId, rids))) {
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("id", re.getId()); l.put("kind", "MENTION");
                l.put("source", "R" + re.getRecordId()); l.put("target", "E" + re.getEntityId()); l.put("role", re.getRole());
                links.add(l);
            }
        }
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("nodes", nodes); g.put("links", links);
        g.put("version", projectService.own(projectId).getCurrentVersion());
        redis.opsForValue().set(key, Json.str(g), Duration.ofHours(6));
        return g;
    }

    public Map<Long, List<String>> tagsOf(Long projectId) {
        Map<Long, String> tagNames = tagMapper.selectList(new LambdaQueryWrapper<Tag>().eq(Tag::getProjectId, projectId))
                .stream().collect(Collectors.toMap(Tag::getId, Tag::getName));
        Map<Long, List<String>> out = new HashMap<>();
        if (tagNames.isEmpty()) return out;
        for (RecordTag rt : recordTagMapper.selectList(new LambdaQueryWrapper<RecordTag>().in(RecordTag::getTagId, tagNames.keySet())))
            out.computeIfAbsent(rt.getRecordId(), k -> new ArrayList<>()).add(tagNames.get(rt.getTagId()));
        return out;
    }

    /** F5.4 待确认关系列表（附两端记录摘要） */
    public List<Map<String, Object>> pending(Long projectId) {
        projectService.own(projectId);
        List<RecordRelation> list = relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, projectId).eq(RecordRelation::getStatus, "PENDING")
                .orderByDesc(RecordRelation::getConfidence));
        return list.stream().map(this::relationView).collect(Collectors.toList());
    }

    public List<Map<String, Object>> relationsOfRecord(Long recordId) {
        return relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                        .and(w -> w.eq(RecordRelation::getSourceRecordId, recordId).or().eq(RecordRelation::getTargetRecordId, recordId))
                        .ne(RecordRelation::getStatus, "REJECTED"))
                .stream().map(this::relationView).collect(Collectors.toList());
    }

    private Map<String, Object> relationView(RecordRelation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId()); m.put("relationType", r.getRelationType()); m.put("confidence", r.getConfidence());
        m.put("reason", r.getReason()); m.put("status", r.getStatus()); m.put("source", r.getSource());
        m.put("sourceRecord", brief(r.getSourceRecordId())); m.put("targetRecord", brief(r.getTargetRecordId()));
        return m;
    }

    private Map<String, Object> brief(Long rid) {
        NoteRecord r = recordMapper.selectById(rid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rid);
        if (r != null) {
            m.put("seqNo", r.getSeqNo()); m.put("title", RecordService.displayTitle(r));
            m.put("summary", r.getSummary() == null ? cut(r.getContent(), 40) : r.getSummary());
            m.put("recordType", r.getRecordType()); m.put("occurredAt", r.getOccurredAt());
        }
        return m;
    }

    private RecordRelation ownRelation(Long id) {
        RecordRelation r = relationMapper.selectById(id);
        if (r == null) throw BizException.notFound("关系");
        projectService.ownWritable(r.getProjectId());
        return r;
    }

    /** F5.4 确认 / 拒绝 / 改类型 */
    @Transactional
    public void confirm(Long relationId, Dtos.ConfirmReq req) {
        RecordRelation r = ownRelation(relationId);
        RecordRelation before = copy(r);
        switch (req.action()) {
            case "CONFIRM" -> r.setStatus("ACTIVE");
            case "REJECT" -> r.setStatus("REJECTED");
            case "CHANGE_TYPE" -> { checkType(req.relationType()); r.setRelationType(req.relationType()); r.setStatus("ACTIVE"); }
            default -> throw new BizException("未知操作");
        }
        r.setConfirmedAt(LocalDateTime.now());
        relationMapper.updateById(r);
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        cs.add("RELATION", r.getId(), "UPDATE", before, r);
        String what = switch (req.action()) { case "CONFIRM" -> "确认"; case "REJECT" -> "拒绝"; default -> "修改类型并确认"; };
        versionService.commit(r.getProjectId(), "USER_CONFIRM", r.getSourceRecordId(), SecurityUtils.uid(),
                what + "关系 R" + r.getSourceRecordId() + "→R" + r.getTargetRecordId(), cs);
    }

    /** 批量确认全部待确认关系 */
    @Transactional
    public int confirmAll(Long projectId) {
        projectService.ownWritable(projectId);
        List<RecordRelation> list = relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, projectId).eq(RecordRelation::getStatus, "PENDING"));
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        for (RecordRelation r : list) {
            RecordRelation before = copy(r);
            r.setStatus("ACTIVE"); r.setConfirmedAt(LocalDateTime.now());
            relationMapper.updateById(r);
            cs.add("RELATION", r.getId(), "UPDATE", before, r);
        }
        versionService.commit(projectId, "USER_CONFIRM", null, SecurityUtils.uid(), "批量确认 " + list.size() + " 条关系", cs);
        return list.size();
    }

    /**
     * 关系方向统一为“旧记录 → 新记录”（按发生时间，相同时按创建顺序）：
     * 例如 #4 延续→ #6 表示 #6 延续了 #4。
     */
    public static void orient(RecordRelation rel, NoteRecord a, NoteRecord b) {
        boolean aFirst = a.getOccurredAt().isBefore(b.getOccurredAt())
                || (a.getOccurredAt().isEqual(b.getOccurredAt()) && a.getId() < b.getId());
        rel.setSourceRecordId(aFirst ? a.getId() : b.getId());
        rel.setTargetRecordId(aFirst ? b.getId() : a.getId());
    }

    /** F5.5 手动新增关系 */
    @Transactional
    public RecordRelation addRelation(Long projectId, Dtos.RelationReq req) {
        projectService.ownWritable(projectId);
        checkType(req.relationType());
        if (req.sourceRecordId().equals(req.targetRecordId())) throw new BizException("不能关联记录自身");
        List<NoteRecord> ends = new java.util.ArrayList<>();
        for (Long rid : List.of(req.sourceRecordId(), req.targetRecordId())) {
            NoteRecord rec = recordMapper.selectById(rid);
            if (rec == null || !rec.getProjectId().equals(projectId)) throw BizException.notFound("记录 R" + rid);
            ends.add(rec);
        }
        RecordRelation r = new RecordRelation();
        r.setProjectId(projectId); orient(r, ends.get(0), ends.get(1));
        r.setRelationType(req.relationType()); r.setConfidence(BigDecimal.ONE);
        r.setReason(req.reason() == null || req.reason().isBlank() ? "用户手动添加" : req.reason());
        r.setStatus("ACTIVE"); r.setSource("USER"); r.setConfirmedAt(LocalDateTime.now());
        relationMapper.insert(r);
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        cs.add("RELATION", r.getId(), "ADD", null, r);
        versionService.commit(projectId, "USER_EDIT", r.getSourceRecordId(), SecurityUtils.uid(),
                "新增关系 R" + r.getSourceRecordId() + "→R" + r.getTargetRecordId(), cs);
        return r;
    }

    @Transactional
    public void updateRelation(Long id, Dtos.RelationUpdateReq req) {
        RecordRelation r = ownRelation(id);
        RecordRelation before = copy(r);
        if (req.relationType() != null) { checkType(req.relationType()); r.setRelationType(req.relationType()); }
        if (req.reason() != null) r.setReason(req.reason());
        relationMapper.updateById(r);
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        cs.add("RELATION", r.getId(), "UPDATE", before, r);
        versionService.commit(r.getProjectId(), "USER_EDIT", r.getSourceRecordId(), SecurityUtils.uid(),
                "修改关系 R" + r.getSourceRecordId() + "→R" + r.getTargetRecordId(), cs);
    }

    @Transactional
    public void deleteRelation(Long id) {
        RecordRelation r = ownRelation(id);
        relationMapper.deleteById(id);
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        cs.add("RELATION", r.getId(), "DELETE", r, null);
        versionService.commit(r.getProjectId(), "USER_EDIT", r.getSourceRecordId(), SecurityUtils.uid(),
                "删除关系 R" + r.getSourceRecordId() + "→R" + r.getTargetRecordId(), cs);
    }

    public List<KgEntity> entities(Long projectId) {
        projectService.own(projectId);
        return entityMapper.selectList(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, projectId)
                .orderByDesc(KgEntity::getMentionCount));
    }

    /** F5.5 实体重命名：旧名称加入别名，便于之后的归并 */
    @Transactional
    public void renameEntity(Long id, String name) {
        KgEntity e = entityMapper.selectById(id);
        if (e == null) throw BizException.notFound("实体");
        projectService.ownWritable(e.getProjectId());
        KgEntity dup = entityMapper.selectOne(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, e.getProjectId())
                .eq(KgEntity::getName, name).ne(KgEntity::getId, id));
        if (dup != null) throw new BizException("已存在同名实体，请使用合并");
        KgEntity before = copy(e);
        List<String> aliases = aliases(e);
        if (!aliases.contains(e.getName())) aliases.add(e.getName());
        e.setName(name); e.setAliases(Json.str(aliases));
        entityMapper.updateById(e);
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        cs.add("ENTITY", id, "UPDATE", before, e);
        versionService.commit(e.getProjectId(), "USER_EDIT", null, SecurityUtils.uid(), "实体「" + before.getName() + "」重命名为「" + name + "」", cs);
    }

    /** F5.5 实体合并：把 from 的提及全部转给 to，from 的名称和别名并入 to 的别名 */
    @Transactional
    public void mergeEntity(Long projectId, Long fromId, Long toId) {
        projectService.ownWritable(projectId);
        if (fromId.equals(toId)) throw new BizException("不能与自身合并");
        KgEntity from = entityMapper.selectById(fromId), to = entityMapper.selectById(toId);
        if (from == null || to == null || !from.getProjectId().equals(projectId) || !to.getProjectId().equals(projectId))
            throw BizException.notFound("实体");
        VersionService.ChangeSet cs = new VersionService.ChangeSet();
        Set<Long> toRecords = recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().eq(RecordEntityRel::getEntityId, toId))
                .stream().map(RecordEntityRel::getRecordId).collect(Collectors.toSet());
        for (RecordEntityRel re : recordEntityMapper.selectList(new LambdaQueryWrapper<RecordEntityRel>().eq(RecordEntityRel::getEntityId, fromId))) {
            if (toRecords.contains(re.getRecordId())) {
                recordEntityMapper.deleteById(re.getId());
                cs.add("RECORD_ENTITY", re.getId(), "DELETE", re, null);
            } else {
                RecordEntityRel before = copy(re);
                re.setEntityId(toId);
                recordEntityMapper.updateById(re);
                cs.add("RECORD_ENTITY", re.getId(), "UPDATE", before, re);
            }
        }
        KgEntity toBefore = copy(to);
        List<String> al = aliases(to);
        for (String a : aliases(from)) if (!al.contains(a)) al.add(a);
        if (!al.contains(from.getName())) al.add(from.getName());
        to.setAliases(Json.str(al));
        entityMapper.updateById(to);
        cs.add("ENTITY", toId, "UPDATE", toBefore, to);
        entityMapper.deleteById(fromId);
        cs.add("ENTITY", fromId, "DELETE", from, null);
        versionService.commit(projectId, "USER_EDIT", null, SecurityUtils.uid(), "实体「" + from.getName() + "」合并到「" + to.getName() + "」", cs);
    }

    public static List<String> aliases(KgEntity e) {
        if (e.getAliases() == null || e.getAliases().isBlank()) return new ArrayList<>();
        try { return new ArrayList<>(Json.parse(e.getAliases(), new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {})); }
        catch (Exception ex) { return new ArrayList<>(); }
    }

    private void checkType(String t) { if (!RELATION_TYPES.contains(t)) throw new BizException("关系类型不合法"); }

    @SuppressWarnings("unchecked")
    static <T> T copy(T o) { return (T) Json.parse(Json.str(o), o.getClass()); }

    static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) + "…" : s; }
}
