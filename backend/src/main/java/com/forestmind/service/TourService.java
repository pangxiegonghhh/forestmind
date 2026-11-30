package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 新手引导：为当前用户准备一个示例项目（记录用本地 Mock 模型解析，不消耗 token），
 * 让引导的每一步都有真实数据可看，而不是空页面。重复调用直接返回已有的示例项目。
 */
@Service
@RequiredArgsConstructor
public class TourService {
    public static final String SAMPLE_NAME = "示例项目 · 毕业设计";
    private final ProjectMapper projectMapper;
    private final ProjectService projectService;
    private final RecordService recordService;
    private final ParseService parseService;
    private final ReportService reportService;
    private final NoteRecordMapper recordMapper;
    private final RecordRelationMapper relationMapper;
    private final ReportMapper reportMapper;

    /** {距今天数, 时, 类型, 内容} */
    private static final Object[][] RECORDS = {
        {9, 10, "THOUGHT", "毕业设计选题：做一个校园二手书交易小程序，解决学长学姐的教材卖不掉、学弟学妹买新书太贵的问题。"},
        {8, 15, "READ", "调研了闲鱼和孔夫子旧书网：闲鱼品类太杂，找教材要翻很久；孔夫子偏收藏类旧书。校园二手书交易小程序的机会在“按课程找教材”。"},
        {7, 11, "DONE", "完成需求分析：按课程检索教材、发布二手书、站内聊天、线下面交确认四个核心功能，画了用例图。"},
        {6, 14, "DONE", "完成数据库设计：用户、教材、课程、订单、消息五张核心表，教材和课程多对多。"},
        {5, 16, "CHANGE", "导师建议去掉站内聊天，改为留联系方式，减少开发量；需求分析里的站内聊天功能删掉，改成一键复制微信号。"},
        {4, 10, "DONE", "完成按课程检索教材的接口和页面，支持输入课程名模糊匹配，数据库设计里给课程名加了索引。"},
        {3, 15, "READ", "读了一篇关于校园二手交易信任问题的论文：信用评价和实名认证是关键。打算加一个简单的学号认证。"},
        {2, 11, "DONE", "完成发布二手书功能：拍照上传封面，填写成色和价格，系统根据课程自动推荐参考价。"},
        {1, 16, "THOUGHT", "下周计划：做学号认证和信用评价，然后开始写毕业论文第三章系统设计。"},
    };

    public synchronized Map<String, Object> sample(Long uid) {
        Project p = projectMapper.selectOne(new LambdaQueryWrapper<Project>()
                .eq(Project::getUserId, uid).eq(Project::getName, SAMPLE_NAME).last("LIMIT 1"));
        if (p == null) p = create(uid);
        return info(p);
    }

    private Project create(Long uid) {
        Project p = projectService.create(uid, new Dtos.ProjectReq(SAMPLE_NAME,
                "完成校园二手书交易小程序的设计与实现，并写完毕业论文。",
                "新手引导自动生成的示例项目，可以随意修改或删除。", LocalDate.now().minusDays(10), LocalDate.now().plusDays(60)));
        AiGateway.runWithMock(() -> {
            for (Object[] r : RECORDS) {
                LocalDateTime at = LocalDate.now().minusDays((Integer) r[0]).atTime((Integer) r[1], 0);
                NoteRecord rec = recordService.createFor(uid, p.getId(),
                        new Dtos.RecordReq((String) r[3], (String) r[2], at, null, null, null), false);
                parseService.parse(rec.getId());
            }
            reportService.generateSync(uid, projectMapper.selectById(p.getId()), "WEEKLY", LocalDate.now().minusDays(6), LocalDate.now());
        });
        projectService.touch(p.getId());
        return projectMapper.selectById(p.getId());
    }

    /** 引导需要的几个 id：一条关联最多的记录、一份成果、它引用的第一条记录 */
    private Map<String, Object> info(Project p) {
        List<NoteRecord> recs = recordMapper.selectList(new LambdaQueryWrapper<NoteRecord>()
                .eq(NoteRecord::getProjectId, p.getId()).eq(NoteRecord::getParseStatus, "DONE").orderByAsc(NoteRecord::getOccurredAt));
        Map<Long, Integer> degree = new HashMap<>();
        for (RecordRelation r : relationMapper.selectList(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, p.getId()).ne(RecordRelation::getStatus, "REJECTED"))) {
            degree.merge(r.getSourceRecordId(), 1, Integer::sum);
            degree.merge(r.getTargetRecordId(), 1, Integer::sum);
        }
        Long focus = recs.stream().max(Comparator.comparingInt(r -> degree.getOrDefault(r.getId(), 0))).map(NoteRecord::getId).orElse(null);
        Report rep = reportMapper.selectOne(new LambdaQueryWrapper<Report>().eq(Report::getProjectId, p.getId())
                .eq(Report::getStatus, "DONE").orderByDesc(Report::getId).last("LIMIT 1"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", p.getId());
        m.put("recordId", focus);
        m.put("reportId", rep == null ? null : rep.getId());
        m.put("pendingCount", relationMapper.selectCount(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, p.getId()).eq(RecordRelation::getStatus, "PENDING")));
        return m;
    }
}
