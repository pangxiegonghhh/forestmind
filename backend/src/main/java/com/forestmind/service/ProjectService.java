package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.common.BizException;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProjectService {
    private final ProjectMapper projectMapper;
    private final NoteRecordMapper recordMapper;
    private final KgEntityMapper entityMapper;
    private final RecordRelationMapper relationMapper;

    /** 数据隔离：只能访问自己的项目 */
    public Project own(Long projectId) {
        Project p = projectMapper.selectById(projectId);
        if (p == null) throw BizException.notFound("项目");
        if (!p.getUserId().equals(SecurityUtils.uid())) throw BizException.forbidden();
        return p;
    }

    /** 写操作额外检查归档状态（归档后只读） */
    public Project ownWritable(Long projectId) {
        Project p = own(projectId);
        if ("ARCHIVED".equals(p.getStatus())) throw new BizException("项目已归档，只读");
        return p;
    }

    public Project create(Long uid, Dtos.ProjectReq req) {
        Project p = new Project();
        p.setUserId(uid);
        apply(p, req);
        p.setStatus("ACTIVE");
        p.setCurrentVersion(0);
        projectMapper.insert(p);
        return p;
    }

    public Project update(Long id, Dtos.ProjectReq req) {
        Project p = ownWritable(id);
        apply(p, req);
        projectMapper.updateById(p);
        return p;
    }

    private void apply(Project p, Dtos.ProjectReq r) {
        if (r.startDate() != null && r.endDate() != null && r.endDate().isBefore(r.startDate()))
            throw new BizException("结束日期不能早于开始日期");
        p.setName(r.name()); p.setGoal(r.goal()); p.setBackground(r.background());
        p.setStartDate(r.startDate()); p.setEndDate(r.endDate());
    }

    public void setStatus(Long id, String status) {
        Project p = own(id);
        if (!List.of("ACTIVE", "ARCHIVED").contains(status)) throw new BizException("状态不合法");
        p.setStatus(status);
        projectMapper.updateById(p);
    }

    public void delete(Long id) {
        own(id);
        projectMapper.deleteById(id);
    }

    /** F2.2 项目列表：卡片展示记录数、最近更新时间，支持搜索和状态筛选 */
    public List<Map<String, Object>> list(Long uid, String keyword, String status) {
        LambdaQueryWrapper<Project> q = new LambdaQueryWrapper<Project>().eq(Project::getUserId, uid)
                .orderByAsc(Project::getStatus).orderByDesc(Project::getUpdatedAt).orderByAsc(Project::getId);
        if (keyword != null && !keyword.isBlank()) q.and(w -> w.like(Project::getName, keyword).or().like(Project::getGoal, keyword));
        if (status != null && !status.isBlank()) q.eq(Project::getStatus, status);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Project p : projectMapper.selectList(q)) {
            Map<String, Object> m = toMap(p);
            m.put("recordCount", recordMapper.selectCount(new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, p.getId())));
            m.put("entityCount", entityMapper.selectCount(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, p.getId())));
            m.put("pendingCount", relationMapper.selectCount(new LambdaQueryWrapper<RecordRelation>()
                    .eq(RecordRelation::getProjectId, p.getId()).eq(RecordRelation::getStatus, "PENDING")));
            NoteRecord last = recordMapper.selectOne(new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, p.getId())
                    .orderByDesc(NoteRecord::getCreatedAt).last("LIMIT 1"));
            m.put("lastRecordAt", last == null ? p.getUpdatedAt() : last.getCreatedAt());
            out.add(m);
        }
        return out;
    }

    /** F2.4 项目概览 */
    public Map<String, Object> overview(Long id) {
        Project p = own(id);
        Map<String, Object> m = toMap(p);
        m.put("recordCount", recordMapper.selectCount(new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, id)));
        m.put("entityCount", entityMapper.selectCount(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, id)));
        m.put("relationCount", relationMapper.selectCount(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, id).eq(RecordRelation::getStatus, "ACTIVE")));
        m.put("pendingCount", relationMapper.selectCount(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, id).eq(RecordRelation::getStatus, "PENDING")));
        // 最近 7 天趋势（补齐没有记录的日期）
        LocalDate today = LocalDate.now();
        Map<String, Long> cnt = new HashMap<>();
        for (Map<String, Object> r : recordMapper.dailyCount(id, today.minusDays(6).atStartOfDay()))
            cnt.put(String.valueOf(r.get("day")), ((Number) r.get("cnt")).longValue());
        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            String d = today.minusDays(i).toString();
            trend.add(Map.of("day", d, "cnt", cnt.getOrDefault(d, 0L)));
        }
        m.put("trend", trend);
        Map<String, Long> types = new LinkedHashMap<>();
        for (String t : List.of("DONE", "READ", "THOUGHT", "CHANGE"))
            types.put(t, recordMapper.selectCount(new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, id).eq(NoteRecord::getRecordType, t)));
        m.put("typeDist", types);
        m.put("topEntities", entityMapper.selectList(new LambdaQueryWrapper<KgEntity>().eq(KgEntity::getProjectId, id)
                .orderByDesc(KgEntity::getMentionCount).last("LIMIT 8")));
        m.put("recentRecords", recordMapper.selectList(new LambdaQueryWrapper<NoteRecord>().eq(NoteRecord::getProjectId, id)
                .select(NoteRecord::getId, NoteRecord::getSummary, NoteRecord::getRecordType, NoteRecord::getOccurredAt, NoteRecord::getParseStatus)
                .orderByDesc(NoteRecord::getOccurredAt).last("LIMIT 5")));
        return m;
    }

    public static Map<String, Object> toMap(Project p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId()); m.put("name", p.getName()); m.put("goal", p.getGoal()); m.put("background", p.getBackground());
        m.put("startDate", p.getStartDate()); m.put("endDate", p.getEndDate()); m.put("status", p.getStatus());
        m.put("currentVersion", p.getCurrentVersion()); m.put("createdAt", p.getCreatedAt()); m.put("updatedAt", p.getUpdatedAt());
        return m;
    }

    public void touch(Long projectId) {
        projectMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Project>()
                .eq(Project::getId, projectId).setSql("updated_at = NOW()"));
    }
}
