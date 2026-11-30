package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.forestmind.common.BizException;
import com.forestmind.common.Json;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 脉络版本管理（F5.6 / F5.7）。
 * 每次批量变更写一条 graph_version 和若干 graph_change（含变更前后快照，备忘录模式），
 * 回退时把目标版本之后的变更按时间倒序反向应用。
 */
@Service
@RequiredArgsConstructor
public class VersionService {
    private final GraphVersionMapper versionMapper;
    private final GraphChangeMapper changeMapper;
    private final ProjectMapper projectMapper;
    private final RecordRelationMapper relationMapper;
    private final KgEntityMapper entityMapper;
    private final RecordEntityRelMapper recordEntityMapper;
    private final StringRedisTemplate redis;

    /** 一次批量变更的收集器 */
    public static class ChangeSet {
        final List<GraphChange> changes = new ArrayList<>();
        public void add(String targetType, Long targetId, String op, Object before, Object after) {
            GraphChange c = new GraphChange();
            c.setTargetType(targetType); c.setTargetId(targetId); c.setOp(op);
            c.setBeforeJson(Json.str(before)); c.setAfterJson(Json.str(after));
            changes.add(c);
        }
        public boolean isEmpty() { return changes.isEmpty(); }
        public int size() { return changes.size(); }
    }

    /** 写入一个新版本；没有变更时不生成版本 */
    public GraphVersion commit(Long projectId, String trigger, Long recordId, Long operatorId, String desc, ChangeSet cs) {
        entityMapper.refreshMentionCount(projectId);
        evictGraphCache(projectId);
        if (cs.isEmpty()) return null;
        Project p = projectMapper.selectById(projectId);
        int no = (p.getCurrentVersion() == null ? 0 : p.getCurrentVersion()) + 1;
        GraphVersion v = new GraphVersion();
        v.setProjectId(projectId); v.setVersionNo(no); v.setTriggerType(trigger);
        v.setTriggerRecordId(recordId); v.setOperatorId(operatorId); v.setDescription(desc);
        versionMapper.insert(v);
        for (GraphChange c : cs.changes) { c.setVersionId(v.getId()); changeMapper.insert(c); }
        projectMapper.update(null, new LambdaUpdateWrapper<Project>().eq(Project::getId, projectId)
                .set(Project::getCurrentVersion, no).setSql("updated_at = NOW()"));
        return v;
    }

    public void evictGraphCache(Long projectId) { redis.delete("graph:" + projectId); }

    public List<Map<String, Object>> list(Long projectId) {
        List<GraphVersion> vs = versionMapper.selectList(new LambdaQueryWrapper<GraphVersion>()
                .eq(GraphVersion::getProjectId, projectId).orderByDesc(GraphVersion::getVersionNo));
        List<Map<String, Object>> out = new ArrayList<>();
        for (GraphVersion v : vs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", v.getId()); m.put("versionNo", v.getVersionNo()); m.put("triggerType", v.getTriggerType());
            m.put("triggerRecordId", v.getTriggerRecordId()); m.put("description", v.getDescription()); m.put("createdAt", v.getCreatedAt());
            m.put("changeCount", changeMapper.selectCount(new LambdaQueryWrapper<GraphChange>().eq(GraphChange::getVersionId, v.getId())));
            out.add(m);
        }
        return out;
    }

    public List<GraphChange> changes(Long projectId, Long versionId) {
        GraphVersion v = versionMapper.selectById(versionId);
        if (v == null || !v.getProjectId().equals(projectId)) throw BizException.notFound("版本");
        return changeMapper.selectList(new LambdaQueryWrapper<GraphChange>().eq(GraphChange::getVersionId, versionId).orderByAsc(GraphChange::getId));
    }

    /** 回退到指定版本号：反向应用之后所有版本的变更，并把回退本身记为一个新版本 */
    @Transactional
    public GraphVersion rollback(Long projectId, int targetNo, Long operatorId) {
        Project p = projectMapper.selectById(projectId);
        if (targetNo < 0 || targetNo >= p.getCurrentVersion()) throw new BizException("只能回退到比当前版本更早的版本");
        List<GraphVersion> later = versionMapper.selectList(new LambdaQueryWrapper<GraphVersion>()
                .eq(GraphVersion::getProjectId, projectId).gt(GraphVersion::getVersionNo, targetNo)
                .orderByDesc(GraphVersion::getVersionNo));
        ChangeSet cs = new ChangeSet();
        for (GraphVersion v : later) {
            List<GraphChange> chs = changeMapper.selectList(new LambdaQueryWrapper<GraphChange>()
                    .eq(GraphChange::getVersionId, v.getId()).orderByDesc(GraphChange::getId));
            for (GraphChange c : chs) reverse(c, cs);
        }
        return commit(projectId, "ROLLBACK", null, operatorId, "回退到版本 v" + targetNo, cs);
    }

    private void reverse(GraphChange c, ChangeSet cs) {
        Class<?> cls = switch (c.getTargetType()) {
            case "RELATION" -> RecordRelation.class;
            case "ENTITY" -> KgEntity.class;
            default -> RecordEntityRel.class;
        };
        Object current = select(c.getTargetType(), c.getTargetId());
        switch (c.getOp()) {
            case "ADD" -> {
                if (current != null) { delete(c.getTargetType(), c.getTargetId()); cs.add(c.getTargetType(), c.getTargetId(), "DELETE", current, null); }
            }
            case "DELETE" -> {
                restore(c.getTargetType(), c.getTargetId());
                Object before = Json.parse(c.getBeforeJson(), cls);
                update(before);
                cs.add(c.getTargetType(), c.getTargetId(), "ADD", null, before);
            }
            case "UPDATE" -> {
                Object before = Json.parse(c.getBeforeJson(), cls);
                update(before);
                cs.add(c.getTargetType(), c.getTargetId(), "UPDATE", current, before);
            }
            default -> { }
        }
    }

    private Object select(String type, Long id) {
        return switch (type) {
            case "RELATION" -> relationMapper.selectById(id);
            case "ENTITY" -> entityMapper.selectById(id);
            default -> recordEntityMapper.selectById(id);
        };
    }
    private void delete(String type, Long id) {
        switch (type) {
            case "RELATION" -> relationMapper.deleteById(id);
            case "ENTITY" -> entityMapper.deleteById(id);
            default -> recordEntityMapper.deleteById(id);
        }
    }
    private void restore(String type, Long id) {
        switch (type) {
            case "RELATION" -> relationMapper.restore(id);
            case "ENTITY" -> entityMapper.restore(id);
            default -> recordEntityMapper.restore(id);
        }
    }
    private void update(Object o) {
        if (o instanceof RecordRelation r) relationMapper.updateById(r);
        else if (o instanceof KgEntity e) entityMapper.updateById(e);
        else if (o instanceof RecordEntityRel re) recordEntityMapper.updateById(re);
    }
}
