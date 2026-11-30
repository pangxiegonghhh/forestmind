package com.forestmind.ai;

import com.forestmind.common.Json;

import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 本地模拟模型：没有配置 API Key 时使用，保证系统可以离线演示。
 * 它读取 LlmRequest.data 中的结构化输入，用规则（词典 + 正则 + 相似度）生成与真实模型格式一致的 JSON / Markdown。
 */
public class MockLlmClient implements LlmClient {

    private static final Pattern EN = Pattern.compile("[A-Za-z][A-Za-z0-9.+#_-]{1,30}");
    private static final Pattern QUOTED = Pattern.compile("[《“「『]([^》”」』]{2,20})[》”」』]");
    /** 事件：只识别句首（或标点后）的“动词 + 宾语”，宾语遇到标点或“和/并”截断 */
    private static final Pattern EVENT = Pattern.compile(
            "(?:^|[。；，！？\\n：])\\s*(完成|实现|修复|搭建|设计|编写|调研|部署|重构|优化|确定|整理)了?([\\u4e00-\\u9fa5A-Za-z0-9]{2,7}?)(?=[：:，,。；（(\\s]|和|并|$)");
    /** 常见技术名词（含空格或连字符的完整名称优先匹配） */
    private static final List<String> TECH = List.of("Spring Boot", "Spring Security", "MyBatis-Plus", "Element Plus", "Vue3", "Vite",
            "Pinia", "ECharts", "Redis", "MySQL", "JWT", "DeepSeek", "WebSocket", "PDFBox", "POI", "SSE", "Markdown", "OpenAI",
            "Notion", "Obsidian", "Prompt", "JSON", "BCrypt", "Nginx", "Docker", "ForestMind");
    private static final Set<String> EN_SKIP = Set.of("api", "web", "mb", "token", "crud", "pdf", "docx", "chat", "completions",
            "agent", "async", "boot", "plus", "security", "element", "force", "ai");
    private static final Pattern PERSON = Pattern.compile("([\\u4e00-\\u9fa5]{1,2})(老师|同学|学长|学姐|组长|导师)");
    private static final Set<String> EN_STOP = Set.of("the", "and", "for", "with", "to", "of", "in", "on", "is", "a", "an",
            "it", "this", "that", "be", "or", "by", "as", "at", "ok", "md", "vs", "id", "http", "https", "www", "com");
    /** 领域词典：词 -> 类型 */
    private static final Map<String, String> DICT = new LinkedHashMap<>();
    static {
        for (String w : List.of("需求分析", "数据库", "ER图", "关系图", "时间轴", "用例图", "类图", "时序图", "登录", "注册",
                "接口", "前端", "后端", "论文", "测试用例", "置信度", "实体归并", "脉络", "周报", "复盘", "部署", "权限",
                "缓存", "异步解析", "版本回退", "溯源", "管理后台", "文件上传", "力导向图", "知识图谱", "向量检索",
                "演示视频", "答辩", "架构图", "评分标准", "课程模板", "非功能需求", "用户画像", "调用统计", "消息推送"))
            DICT.put(w, "CONCEPT");
    }
    private static final Map<String, List<String>> TAG_RULES = new LinkedHashMap<>();
    static {
        TAG_RULES.put("前端", List.of("vue", "echarts", "页面", "前端", "element", "组件", "样式", "pinia", "路由"));
        TAG_RULES.put("后端", List.of("spring", "接口", "后端", "mybatis", "redis", "jwt", "控制器", "service"));
        TAG_RULES.put("数据库", List.of("mysql", "数据库", "表", "er图", "索引", "字段"));
        TAG_RULES.put("AI", List.of("模型", "prompt", "deepseek", "大模型", "提取", "置信度", "llm", "agent"));
        TAG_RULES.put("论文", List.of("论文", "章节", "模板", "排版", "参考文献", "摘要"));
        TAG_RULES.put("测试", List.of("测试", "bug", "用例", "修复", "报错", "异常"));
        TAG_RULES.put("设计", List.of("设计", "架构", "用例图", "类图", "时序图", "需求"));
    }
    private static final Map<String, String> TYPE_LABEL = Map.of("DONE", "进展", "READ", "阅读", "THOUGHT", "想法", "CHANGE", "调整");

    @Override
    public String name() { return "mock-llm"; }

    @Override
    public LlmResult chat(LlmRequest req) {
        String out = switch (req.task()) {
            case "EXTRACT" -> extract(req.data());
            case "RELATE" -> relate(req.data());
            case "REPORT" -> report(req.data());
            default -> "{}";
        };
        return new LlmResult(out, name(), estimate(req), Math.max(1, out.length() * 2 / 3));
    }

    @Override
    public LlmResult chatStream(LlmRequest req, Consumer<String> onDelta) {
        LlmResult r = chat(req);
        String s = r.content();
        for (int i = 0; i < s.length(); i += 6) {
            onDelta.accept(s.substring(i, Math.min(s.length(), i + 6)));
            try { Thread.sleep(12); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        return r;
    }

    private int estimate(LlmRequest req) {
        return req.messages().stream().mapToInt(m -> m.content().length()).sum() * 2 / 3;
    }

    // ---------------- 信息提取 ----------------
    @SuppressWarnings("unchecked")
    private String extract(Map<String, Object> d) {
        String content = String.valueOf(d.getOrDefault("content", ""));
        String plain = content.replaceAll("(?m)^\\s*([#>*\\-]+|\\d+\\.)\\s*", "").replace("`", "").replace("**", "").trim();
        String lower = plain.toLowerCase();
        List<Map<String, Object>> known = (List<Map<String, Object>>) d.getOrDefault("knownEntities", List.of());

        LinkedHashMap<String, Map<String, Object>> objects = new LinkedHashMap<>();
        // 1. 已有实体（含别名）优先复用
        for (Map<String, Object> k : known) {
            String name = String.valueOf(k.get("name"));
            List<String> names = new ArrayList<>(List.of(name));
            Object al = k.get("aliases");
            if (al instanceof List<?> l) l.forEach(a -> names.add(String.valueOf(a)));
            for (String n : names) {
                if (n.length() >= 2 && lower.contains(n.toLowerCase()) && !"EVENT".equals(k.get("type"))) {
                    objects.putIfAbsent(name.toLowerCase(), obj(name, String.valueOf(k.get("type")), "提及"));
                    break;
                }
            }
        }
        // 2. 书名号 / 引号中的术语
        Matcher q = QUOTED.matcher(plain);
        while (q.find()) objects.putIfAbsent(q.group(1).toLowerCase(), obj(q.group(1), "CONCEPT", "引用"));
        // 3. 人物
        Matcher p = PERSON.matcher(plain);
        while (p.find()) objects.putIfAbsent(p.group().toLowerCase(), obj(p.group(), "PERSON", "参与者"));
        // 4. 英文技术名词：先匹配完整技术名，再补充驼峰词、下划线标识符（如表名）
        Set<String> covered = new HashSet<>();
        for (String t : TECH) {
            if (lower.contains(t.toLowerCase())) {
                objects.putIfAbsent(t.toLowerCase(), obj(t, "OBJECT", "使用工具"));
                covered.addAll(Arrays.asList(t.toLowerCase().split("[ \\-]")));
            }
        }
        Matcher e = EN.matcher(plain);
        while (e.find()) {
            String w = e.group().replaceAll("[.\\-_]+$", "");
            String lw = w.toLowerCase();
            if (w.length() < 3 || EN_STOP.contains(lw) || EN_SKIP.contains(lw) || covered.contains(lw) || w.matches("[A-Za-z]?\\d+.*")) continue;
            boolean identifier = w.contains("_") || !w.equals(lw) && !w.equals(w.toUpperCase()); // snake_case 或驼峰
            if (!identifier) continue;
            objects.putIfAbsent(lw, obj(w, "OBJECT", "相关对象"));
        }
        // 5. 领域词典
        for (var en : DICT.entrySet()) {
            if (lower.contains(en.getKey().toLowerCase())) objects.putIfAbsent(en.getKey().toLowerCase(), obj(en.getKey(), en.getValue(), "主题"));
        }
        List<Map<String, Object>> objList = objects.values().stream().limit(7).collect(Collectors.toList());

        // 事件
        LinkedHashSet<String> events = new LinkedHashSet<>();
        Matcher ev = EVENT.matcher(plain);
        while (ev.find() && events.size() < 2) events.add(ev.group(1) + ev.group(2));
        List<Map<String, Object>> evList = events.stream()
                .map(n -> Map.<String, Object>of("name", n, "description", "记录中描述的事件"))
                .collect(Collectors.toList());

        // 标签
        List<String> tags = new ArrayList<>();
        tags.add(TYPE_LABEL.getOrDefault(String.valueOf(d.get("recordType")), "记录"));
        for (var t : TAG_RULES.entrySet()) {
            if (tags.size() >= 4) break;
            if (t.getValue().stream().anyMatch(lower::contains)) tags.add(t.getKey());
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("title", shortTitle(summary(plain)));
        out.put("summary", summary(plain));
        out.put("events", evList);
        out.put("objects", objList);
        out.put("tags", tags);
        return Json.str(out);
    }

    private static Map<String, Object> obj(String name, String type, String role) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name); m.put("type", type); m.put("role", role); m.put("description", "");
        return m;
    }

    /** 短标题：取摘要的第一个分句，最多 14 个字 */
    public static String shortTitle(String s) {
        if (s == null) return "";
        String t = "";
        for (String seg : s.split("[，,：:；;（(。！？!?\\n]")) { // 跳过“想法：”这类过短的开头
            seg = seg.replaceAll("[“”\"]", "").trim();
            if (t.isEmpty() || t.length() < 4) t = seg.length() > t.length() ? seg : t;
            if (t.length() >= 4) break;
        }
        if (t.isEmpty()) t = s.trim();
        return t.length() > 14 ? t.substring(0, 13) + "…" : t;
    }

    private static String titleOf(List<Map<String, Object>> recs, Object id) {
        return recs.stream().filter(r -> String.valueOf(r.get("id")).equals(String.valueOf(id))).findFirst()
                .map(r -> shortTitle(String.valueOf(r.get("summary")))).orElse("之前的记录");
    }

    static String summary(String plain) {
        String first = plain.split("[。！？!?\\n]")[0].replaceAll("\\s+", " ").trim();
        if (first.isEmpty()) first = plain.trim();
        return first.length() > 60 ? first.substring(0, 58) + "…" : first;
    }

    // ---------------- 关联判断 ----------------
    @SuppressWarnings("unchecked")
    private String relate(Map<String, Object> d) {
        Map<String, Object> rec = (Map<String, Object>) d.get("record");
        List<Map<String, Object>> cands = (List<Map<String, Object>>) d.getOrDefault("candidates", List.of());
        String content = String.valueOf(rec.get("content"));
        Set<String> ents = lowerSet((List<Object>) rec.getOrDefault("entities", List.of()));
        Set<String> grams = bigrams(content);
        String type = relationType(content);

        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> c : cands) {
            Set<String> ce = lowerSet((List<Object>) c.getOrDefault("entities", List.of()));
            Set<String> shared = new LinkedHashSet<>(ents);
            shared.retainAll(ce);
            double jac = jaccard(grams, bigrams(String.valueOf(c.get("content"))));
            double score = 0.5 + 0.15 * Math.min(shared.size(), 4) + 0.8 * jac;
            boolean latest = Boolean.TRUE.equals(c.get("latest"));
            if (shared.isEmpty() && !latest) continue;
            if (latest) score += 0.3;
            score = Math.min(0.97, score);
            if (score < 0.5) continue;
            String t = type;
            if ("CONTINUE".equals(t) && shared.isEmpty()) t = "CONTINUE";
            String reason = shared.isEmpty()
                    ? "两条记录时间相邻、内容表述相近，推测为" + label(t) + "关系"
                    : "两条记录都涉及「" + String.join("、", shared.stream().limit(3).toList()) + "」，判断为" + label(t) + "关系";
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("target", "R" + c.get("id"));
            m.put("type", t);
            m.put("confidence", Math.round(score * 100) / 100.0);
            m.put("reason", reason);
            out.add(m);
        }
        out.sort((a, b) -> Double.compare((double) b.get("confidence"), (double) a.get("confidence")));
        return Json.str(Map.of("relations", out.stream().limit(2).toList()));
    }

    static String relationType(String content) {
        if (content.matches("(?s).*(修改|修正|改为|改成|纠正|推翻|调整为|改用|有误|不对).*")) return "REVISE";
        if (content.matches("(?s).*(对比|相比|比较|不如|优于|区别).*")) return "CONTRAST";
        if (content.matches("(?s).*(根据|基于|参考|依据|按照|借鉴).*")) return "BASIS";
        if (content.matches("(?s).*(另一个|新思路|换个|另外尝试|新方向|分支|另起).*")) return "BRANCH";
        return "CONTINUE";
    }

    static String label(String t) {
        return switch (t) {
            case "REVISE" -> "修正"; case "CONTRAST" -> "对比"; case "BASIS" -> "依据"; case "BRANCH" -> "新分支";
            default -> "延续";
        };
    }

    private static Set<String> lowerSet(List<Object> l) {
        return l.stream().map(o -> String.valueOf(o).toLowerCase()).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> bigrams(String s) {
        String t = s.replaceAll("[\\s\\p{Punct}，。！？、；：“”‘’（）《》]+", "");
        Set<String> g = new HashSet<>();
        for (int i = 0; i + 2 <= t.length(); i++) g.add(t.substring(i, i + 2).toLowerCase());
        return g;
    }

    private static double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        Set<String> i = new HashSet<>(a); i.retainAll(b);
        Set<String> u = new HashSet<>(a); u.addAll(b);
        return (double) i.size() / u.size();
    }

    // ---------------- 成果生成 ----------------
    @SuppressWarnings("unchecked")
    private String report(Map<String, Object> d) {
        List<Map<String, Object>> recs = (List<Map<String, Object>>) d.getOrDefault("records", List.of());
        List<Map<String, Object>> rels = (List<Map<String, Object>>) d.getOrDefault("relations", List.of());
        String type = String.valueOf(d.get("reportType"));
        String pname = String.valueOf(d.get("projectName"));
        String range = d.get("rangeStart") + " 至 " + d.get("rangeEnd");
        StringBuilder sb = new StringBuilder();
        if (recs.isEmpty()) {
            return "# " + pname + "\n\n所选时间范围（" + range + "）内没有记录，无法生成内容。\n";
        }
        Map<String, List<Map<String, Object>>> byType = recs.stream()
                .collect(Collectors.groupingBy(r -> String.valueOf(r.get("type")), LinkedHashMap::new, Collectors.toList()));
        Map<String, List<Long>> entityRefs = new LinkedHashMap<>();
        for (Map<String, Object> r : recs)
            for (Object e : (List<Object>) r.getOrDefault("entities", List.of()))
                entityRefs.computeIfAbsent(String.valueOf(e), k -> new ArrayList<>()).add(((Number) r.get("id")).longValue());
        List<Map.Entry<String, List<Long>>> topEntities = entityRefs.entrySet().stream()
                .sorted((a, b) -> b.getValue().size() - a.getValue().size()).limit(5).toList();

        switch (type) {
            case "REVIEW" -> {
                sb.append("# ").append(pname).append(" 阶段复盘\n\n");
                sb.append("> 时间范围：").append(range).append("，共 ").append(recs.size()).append(" 条记录\n\n");
                sb.append("## 一、目标回顾\n\n").append(nz(d.get("goal"), "本项目")).append(" [R").append(recs.get(0).get("id")).append("]\n\n");
                sb.append("## 二、过程回顾\n\n");
                for (Map<String, Object> r : recs) sb.append("- ").append(str(r.get("occurredAt")).substring(0, 10)).append("：").append(r.get("summary")).append(" ").append(ref(r)).append("\n");
                sb.append("\n## 三、关键转折\n\n");
                List<Map<String, Object>> turns = rels.stream().filter(x -> List.of("REVISE", "BRANCH").contains(x.get("type"))).toList();
                if (turns.isEmpty()) sb.append("- 本阶段工作基本按计划延续推进，未出现方向性调整 ").append(ref(recs.get(recs.size() - 1))).append("\n");
                for (Map<String, Object> t : turns)
                    sb.append("- R").append(t.get("source")).append(" 对 R").append(t.get("target")).append(" 进行了").append(label(str(t.get("type"))))
                      .append("，说明方案在实践中得到了调整 [R").append(t.get("source")).append("][R").append(t.get("target")).append("]\n");
                sb.append("\n## 四、经验与教训\n\n");
                for (Map.Entry<String, List<Long>> e : topEntities)
                    sb.append("- 「").append(e.getKey()).append("」在本阶段被反复提及 ").append(e.getValue().size()).append(" 次，是投入最多的方向 ").append(refs(e.getValue())).append("\n");
                sb.append("\n## 五、结论\n\n本阶段围绕").append(topEntities.isEmpty() ? "项目目标" : "「" + topEntities.get(0).getKey() + "」")
                  .append("推进，主要进展已在上文逐条溯源 ").append(ref(recs.get(recs.size() - 1))).append("\n");
            }
            case "OUTLINE" -> {
                sb.append("# ").append(pname).append(" 汇报提纲\n\n");
                sb.append("## 1. 项目目标\n\n- ").append(nz(d.get("goal"), "项目目标")).append(" [R").append(recs.get(0).get("id")).append("]\n\n");
                int i = 2;
                for (Map.Entry<String, List<Long>> e : topEntities) {
                    sb.append("## ").append(i++).append(". ").append(e.getKey()).append("\n\n");
                    for (Long id : e.getValue().stream().limit(3).toList()) {
                        recs.stream().filter(r -> ((Number) r.get("id")).longValue() == id).findFirst()
                            .ifPresent(r -> sb.append("- ").append(r.get("summary")).append(" [R").append(id).append("]\n"));
                    }
                    sb.append("\n");
                }
                sb.append("## ").append(i).append(". 下一步\n\n- 根据最近的想法继续推进 ").append(ref(recs.get(recs.size() - 1))).append("\n");
            }
            default -> {
                sb.append("# ").append(pname).append(" 周报\n\n");
                sb.append("> 时间范围：").append(range).append("，共 ").append(recs.size()).append(" 条记录\n\n");
                sb.append("## 本周概览\n\n本周共记录 ").append(recs.size()).append(" 条，其中进展 ").append(cnt(byType, "DONE"))
                  .append(" 条、阅读 ").append(cnt(byType, "READ")).append(" 条、想法 ").append(cnt(byType, "THOUGHT"))
                  .append(" 条、调整 ").append(cnt(byType, "CHANGE")).append(" 条。");
                if (!topEntities.isEmpty()) sb.append("重点关注「").append(topEntities.get(0).getKey()).append("」 ").append(refs(topEntities.get(0).getValue()));
                sb.append("\n\n## 主要进展\n\n");
                for (Map<String, Object> r : concat(byType.get("DONE"), byType.get("CHANGE"))) sb.append("- ").append(r.get("summary")).append(" ").append(ref(r)).append("\n");
                List<Map<String, Object>> rt = concat(byType.get("READ"), byType.get("THOUGHT"));
                if (!rt.isEmpty()) {
                    sb.append("\n## 阅读与思考\n\n");
                    for (Map<String, Object> r : rt) sb.append("- ").append(r.get("summary")).append(" ").append(ref(r)).append("\n");
                }
                List<Map<String, Object>> rev = rels.stream().filter(x -> "REVISE".equals(x.get("type"))).toList();
                if (!rev.isEmpty()) {
                    sb.append("\n## 问题与修正\n\n");
                    for (Map<String, Object> x : rev) sb.append("- ").append(titleOf(recs, x.get("source"))).append(" 修正了「").append(titleOf(recs, x.get("target"))).append("」中的做法 [R").append(x.get("source")).append("]\n");
                }
                sb.append("\n## 下周计划\n\n");
                List<Map<String, Object>> th = byType.getOrDefault("THOUGHT", List.of());
                if (th.isEmpty()) sb.append("- 延续本周工作 ").append(ref(recs.get(recs.size() - 1))).append("\n");
                for (Map<String, Object> r : th) sb.append("- 落实想法：").append(r.get("summary")).append(" ").append(ref(r)).append("\n");
            }
        }
        sb.append("\n---\n*本内容由森迹 AI 根据项目记录自动生成，方括号编号可点击跳回原始记录。*\n");
        return sb.toString();
    }

    private static List<Map<String, Object>> concat(List<Map<String, Object>> a, List<Map<String, Object>> b) {
        List<Map<String, Object>> l = new ArrayList<>();
        if (a != null) l.addAll(a);
        if (b != null) l.addAll(b);
        return l;
    }
    private static int cnt(Map<String, List<Map<String, Object>>> m, String k) { return m.getOrDefault(k, List.of()).size(); }
    private static String ref(Map<String, Object> r) { return "[R" + r.get("id") + "]"; }
    private static String refs(List<Long> ids) { return ids.stream().distinct().limit(3).map(i -> "[R" + i + "]").collect(Collectors.joining()); }
    private static String str(Object o) { return String.valueOf(o); }
    private static String nz(Object o, String def) { return o == null || String.valueOf(o).isBlank() ? def : String.valueOf(o); }
}
