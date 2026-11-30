package com.forestmind.ai;

import java.util.Map;

/** 默认 Prompt 模板；首次启动写入 sys_config，管理员可在后台修改（F7.4） */
public final class PromptTemplates {
    private PromptTemplates() {}

    public static final String SYSTEM = "你是“森迹 ForestMind”个人知识 Agent。你帮助用户把零散的项目记录整理成有脉络的知识结构。"
            + "你只做提取和归纳，绝不改写或编造用户的原始记录。";

    public static final String EXTRACT = """
            项目名称：{projectName}
            项目目标：{goal}
            项目背景：{background}
            项目中已有的实体：{knownEntities}

            记录类型：{recordType}；发生时间：{occurredAt}
            记录原文：
            {content}
            {attachments}

            请从这条记录中提取信息，只输出 JSON，格式如下：
            {"title":"不超过12字的短标题","summary":"不超过60字的一句话摘要","events":[{"name":"事件名","description":"一句话描述"}],"objects":[{"name":"对象名","type":"OBJECT|PERSON|CONCEPT","role":"在记录中的角色，如主题、使用工具","description":"一句话描述"}],"tags":["标签"]}
            要求：
            1. 对象名优先复用“已有实体”中的名称，同一事物不要换说法；
            2. 最多 8 个对象、3 个事件、4 个标签；
            3. 只提取原文中出现的信息，不要编造。
            """;

    public static final String RELATE = """
            项目目标：{goal}

            新记录 R{recordId}（{occurredAt}）：
            {content}

            候选历史记录：
            {candidates}

            请判断新记录与每条候选记录之间是否存在下列关系之一：
            CONTINUE 延续（在之前工作的基础上继续推进）、BASIS 依据（以之前的内容为依据或参考）、
            REVISE 修正（修改或推翻了之前的做法、结论）、CONTRAST 对比（与之前的方案做比较）、BRANCH 新分支（开启了新的方向）。
            只输出 JSON：{"relations":[{"target":"R12","type":"CONTINUE","confidence":0.85,"reason":"不超过60字的判断理由"}]}
            没有关系的候选不要输出；confidence 是 0 到 1 之间的小数，表示你的把握程度。
            """;

    public static final String REPORT = """
            请为项目「{projectName}」生成一份{reportTypeName}，时间范围 {rangeStart} 至 {rangeEnd}。
            项目目标：{goal}

            该时间范围内的记录如下（R 开头为记录编号）：
            {records}

            记录之间的脉络关系：
            {relations}

            写作要求：
            1. 使用 Markdown，包含若干二级标题，语言简洁；
            2. 每一条结论或事实后面必须用 [R编号] 标注来源，例如 [R12]，可以连续标注多个；
            3. 只能引用上面给出的记录编号，不得编造编号或内容；
            4. {typeHint}
            """;

    public static final Map<String, String> TYPE_HINT = Map.of(
            "WEEKLY", "周报结构：本周概览、主要进展、阅读与思考、问题与修正、下周计划。",
            "REVIEW", "复盘结构：目标回顾、过程回顾、关键转折、经验与教训、结论。",
            "OUTLINE", "汇报提纲：按脉络中的主要分支（核心实体）分节，每节 2-3 个要点。");

    public static final Map<String, String> TYPE_NAME = Map.of("WEEKLY", "周报", "REVIEW", "阶段复盘", "OUTLINE", "汇报提纲");

    /** 简单的 {变量} 替换 */
    public static String fill(String tpl, Map<String, ?> vars) {
        String s = tpl;
        for (var e : vars.entrySet()) s = s.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : String.valueOf(e.getValue()));
        return s;
    }
}
