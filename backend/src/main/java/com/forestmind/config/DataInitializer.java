package com.forestmind.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.service.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 首次启动时初始化：管理员 admin/admin123、演示用户 demo/demo123，
 * 以及一个“森迹课设开发”演示项目（24 条记录，用 Mock 模型解析，不消耗真实 token）。
 */
@Slf4j
@Component
@org.springframework.core.annotation.Order(10)
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {
    private final SysUserMapper userMapper;
    private final PasswordEncoder encoder;
    private final ProjectService projectService;
    private final RecordService recordService;
    private final ParseService parseService;
    private final ReportService reportService;
    private final ProjectMapper projectMapper;
    private final RecordRelationMapper relationMapper;
    private final AiCallLogMapper aiCallLogMapper;

    @Value("${forestmind.demo-data}")
    private boolean demoData;

    /** {距今天数, 时, 类型, 内容} */
    private static final Object[][] RECORDS = {
        {20, 9, "THOUGHT", "课设选题定为把比赛项目“森迹 ForestMind”精简成 Web 版。核心是一个个人知识 Agent：把零散记录自动整理成有脉络的知识结构，最后能生成可溯源的周报。"},
        {20, 15, "READ", "阅读《软件设计方法与实践》课程论文模板和评分标准，系统实现 25 分、系统展示 21 分、需求分析 20 分，论文要按 0-5 章编排。"},
        {19, 10, "DONE", "完成需求分析初稿：确定 7 个模块约 40 个功能点，其中 P0 约 20 个，构成“项目→记录→AI 解析→脉络→成果”的最小闭环。"},
        {18, 14, "DONE", "完成数据库设计，共 16 张表，画了 ER图。脉络图的节点是记录和实体，边是 record_relation 和 record_entity。MySQL 8，字符集 utf8mb4。"},
        {18, 20, "READ", "参考 DeepSeek 的 API 文档，接口兼容 OpenAI 的 chat/completions 格式，支持 response_format=json_object，方便让模型稳定输出 JSON。"},
        {17, 11, "DONE", "搭建后端骨架：Spring Boot 3 + MyBatis-Plus + Spring Security，登录使用 JWT，Redis 记录会话，退出时删除 Redis 里的 token 让 JWT 立即失效。"},
        {16, 16, "DONE", "完成前端骨架：Vue3 + Vite + Element Plus + Pinia，实现登录、注册页面和路由守卫，普通用户访问管理后台会被拦截。"},
        {15, 10, "DONE", "实现项目 CRUD 和记录录入，记录支持 Markdown，文件上传限制 20MB，PDF 用 PDFBox 抽取文本，docx 用 POI 抽取。"},
        {14, 15, "THOUGHT", "想法：AI 解析不能阻塞用户保存记录，应该做成异步解析，保存后入队，由线程池执行，解析完成再用 WebSocket 推送通知。"},
        {13, 10, "DONE", "根据上面的想法实现异步解析：@Async 线程池 + 失败自动重试 3 次，解析状态分为待解析、解析中、已完成、失败，前端记录列表实时刷新。"},
        {12, 14, "DONE", "实现信息提取 Prompt：把项目目标、背景和记录原文发给 DeepSeek，要求返回摘要、事件、对象、标签的 JSON，并做了 JSON 容错处理。"},
        {12, 19, "CHANGE", "实体归并有问题：“ECharts”和“echarts”被当成两个实体。修改为按名称小写、去空格后匹配，并支持别名，同名复用。"},
        {11, 10, "DONE", "实现关联判断：取最近 8 条记录和共享实体的历史记录作候选，让模型判断延续、依据、修正、对比、新分支五种关系，并给出置信度。"},
        {11, 16, "THOUGHT", "置信度分流：≥0.8 自动生效，0.5-0.8 进入待确认，<0.5 丢弃。待确认的关系要在前端弹窗里让用户确认、拒绝或改类型。"},
        {10, 11, "DONE", "完成脉络视图的时间轴：按日期纵向排列记录卡片，显示摘要和标签，点击进入记录详情。"},
        {9, 15, "DONE", "用 ECharts 力导向图实现关系图：节点是记录和实体，边按关系类型着色，待确认的边画成虚线，支持拖拽、缩放和点击高亮邻居。"},
        {8, 10, "CHANGE", "关系图节点太多时很乱，调整为默认隐藏只被提及一次的实体，并增加按标签和时间段过滤，ECharts 的 force 参数改为 repulsion=180。"},
        {7, 14, "DONE", "实现脉络版本：每次 AI 解析或用户修正生成一个版本，graph_change 保存变更前后快照，回退时反向应用，相当于备忘录模式。"},
        {6, 10, "READ", "对比了 Notion、Obsidian 和聊天式 AI：笔记软件需要手动整理结构，聊天式 AI 总结不能溯源，森迹的区别在于脉络自动生长和结论可溯源。"},
        {5, 15, "DONE", "实现周报和复盘生成：选择时间范围，汇总记录与脉络后让模型生成 Markdown，并用 SSE 流式输出，生成时逐字显示。"},
        {4, 11, "DONE", "实现结论溯源：要求模型在每条结论后标 [R编号]，后端校验编号是否存在并写入 report_citation，前端点击角标跳回原文并高亮。"},
        {3, 16, "DONE", "完成管理后台：用户管理、调用统计（ECharts 折线图 + 用户排行）、模型与 Prompt 配置，管理员可以在线修改置信度阈值。"},
        {2, 10, "THOUGHT", "下一步计划：准备演示数据，录制演示视频，补齐论文第 3 章的运行截图，还要写系统测试用例。"},
        {1, 14, "CHANGE", "测试时发现用户可以访问别人的项目，修复为所有接口按 user_id 做数据隔离；同时补充了 20 条功能测试用例。"},
    };

    @Override
    public void run(ApplicationArguments args) {
        if (userMapper.selectCount(null) > 0) return;
        SysUser admin = user("admin", "admin@forestmind.local", "admin123", "系统管理员", "ADMIN");
        SysUser demo = user("demo", "demo@forestmind.local", "demo123", "森迹同学", "USER");
        log.info("已创建账号 admin/admin123（管理员）、demo/demo123（普通用户）");
        if (!demoData) return;

        Project p = projectService.create(demo.getId(), new Dtos.ProjectReq("森迹课设开发",
                "4 周内完成森迹 ForestMind Web 版，跑通“项目→记录→AI 解析→脉络→成果”闭环，12 月 29 日提交论文、源码和演示视频。",
                "《软件设计方法与实践》课程设计，由鸿蒙比赛方案精简而来。技术栈 Vue3 + Spring Boot + MySQL + Redis + DeepSeek。",
                LocalDate.now().minusDays(21), LocalDate.now().plusDays(10)));
        AiGateway.runWithMock(() -> {
            for (Object[] r : RECORDS) {
                LocalDateTime at = LocalDate.now().minusDays((Integer) r[0]).atTime((Integer) r[1], 0);
                NoteRecord rec = recordService.createFor(demo.getId(), p.getId(),
                        new Dtos.RecordReq((String) r[3], (String) r[2], at, null, null, null), false);
                parseService.parse(rec.getId());
            }
            Project fresh = projectMapper.selectById(p.getId());
            reportService.generateSync(demo.getId(), fresh, "WEEKLY", LocalDate.now().minusDays(6), LocalDate.now());
            reportService.generateSync(demo.getId(), fresh, "REVIEW", LocalDate.now().minusDays(21), LocalDate.now());
        });
        aiCallLogMapper.alignDemoLogs(p.getId());
        long pending = relationMapper.selectCount(new LambdaQueryWrapper<RecordRelation>()
                .eq(RecordRelation::getProjectId, p.getId()).eq(RecordRelation::getStatus, "PENDING"));
        log.info("演示项目已生成：{} 条记录，{} 条待确认关系", RECORDS.length, pending);

        projectService.create(demo.getId(), new Dtos.ProjectReq("机器学习自学笔记",
                "系统学习吴恩达机器学习课程，完成 3 个小项目", "利用课余时间自学", LocalDate.now().minusDays(5), null));
        Project arch = projectService.create(demo.getId(), new Dtos.ProjectReq("大创项目申报（已结束）",
                "完成大学生创新创业项目申报书", "上学期的项目", LocalDate.now().minusDays(120), LocalDate.now().minusDays(60)));
        arch.setStatus("ARCHIVED");
        projectMapper.updateById(arch);
        try { Thread.sleep(1100); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        projectService.touch(p.getId()); // 让演示项目排在列表最前
    }

    private SysUser user(String name, String email, String pwd, String nick, String role) {
        SysUser u = new SysUser();
        u.setUsername(name); u.setEmail(email); u.setPassword(encoder.encode(pwd)); u.setNickname(nick);
        u.setRole(role); u.setStatus(1); u.setDailyQuota(500);
        userMapper.insert(u);
        return u;
    }
}
