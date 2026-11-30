package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.ai.PromptTemplates;
import com.forestmind.entity.SysConfig;
import com.forestmind.mapper.SysConfigMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 系统配置（sys_config），内存缓存，修改后立即生效 */
@Service
@RequiredArgsConstructor
public class ConfigService {
    private final SysConfigMapper mapper;
    private final com.forestmind.security.CryptoUtil crypto;
    /** 敏感配置：入库前加密（值以 enc: 开头），读取用 getSecret() */
    public static final java.util.Set<String> SECRET_KEYS = java.util.Set.of("ai.api-key");
    private static final String ENC = "enc:";
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    @Value("${forestmind.ai.provider}") private String provider;
    @Value("${forestmind.ai.base-url}") private String baseUrl;
    @Value("${forestmind.ai.api-key}") private String apiKey;
    @Value("${forestmind.ai.model}") private String model;

    @PostConstruct
    public void init() {
        Map<String, String[]> defaults = new LinkedHashMap<>();
        defaults.put("ai.provider", new String[]{provider, "模型供应商：deepseek（默认）/ openai（其他兼容 OpenAI 格式的接口）/ mock（本地模拟，无需 Key）"});
        defaults.put("ai.base-url", new String[]{baseUrl, "接口地址，DeepSeek 为 https://api.deepseek.com"});
        defaults.put("ai.api-key", new String[]{"", "系统 API Key（加密存储，可留空）。推荐只通过环境变量 DEEPSEEK_API_KEY 提供，环境变量的值只在内存中读取，不会写入数据库"});
        defaults.put("ai.model", new String[]{model, "系统默认模型：deepseek-flash 或 deepseek-v4-pro"});
        defaults.put("ai.models", new String[]{"[{\"id\":\"deepseek-flash\",\"name\":\"DeepSeek-V4.1-Flash-1017\",\"desc\":\"速度快、价格低，推荐\"},{\"id\":\"deepseek-v4-pro\",\"name\":\"DeepSeek-V4-Pro-0813\",\"desc\":\"能力更强，价格约为 Flash 的 3~5 倍\"}]", "可选模型列表（id 为接口模型名，name 为前端显示名）"});
        defaults.put("ai.price", new String[]{"{\"deepseek-flash\":{\"hit\":0.04,\"miss\":2,\"out\":8},\"deepseek-v4-pro\":{\"hit\":0.3,\"miss\":9,\"out\":27}}", "模型单价（元/百万 tokens，高峰时段价）：hit=输入缓存命中，miss=输入缓存未命中，out=输出。来源：DeepSeek 官方价格页"});
        defaults.put("ai.price.offpeak", new String[]{"0.5", "空闲时段价格系数（DeepSeek 空闲时段为高峰价的一半）"});
        defaults.put("ai.thinking", new String[]{"disabled", "思考模式：disabled（关闭，解析更快更省）/ enabled（开启）"});
        defaults.put("ai.ocr.mode", new String[]{"AUTO", "文件解析：AUTO（图片和扫描件走 DeepSeek 文件解析，其余本地抽取）/ ALWAYS（附件全部走 DeepSeek）/ OFF（只用本地抽取）"});
        defaults.put("ai.ocr.price-per-page", new String[]{"0.0015", "文件解析与 OCR 单价（元/页），官方价 1.5 元/1000 页"});
        defaults.put("ai.confidence.auto", new String[]{"0.8", "置信度不低于该值的关系自动生效"});
        defaults.put("ai.confidence.pending", new String[]{"0.5", "置信度介于两者之间的关系进入待确认，低于该值丢弃"});
        defaults.put("ai.candidate.limit", new String[]{"8", "关联判断时取最近 N 条记录作为候选"});
        defaults.put("prompt.extract", new String[]{PromptTemplates.EXTRACT, "信息提取 Prompt 模板"});
        defaults.put("prompt.relate", new String[]{PromptTemplates.RELATE, "关联判断 Prompt 模板"});
        defaults.put("prompt.report", new String[]{PromptTemplates.REPORT, "成果生成 Prompt 模板"});
        for (var e : defaults.entrySet()) {
            if (mapper.selectCount(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, e.getKey())) == 0) {
                SysConfig c = new SysConfig();
                c.setConfigKey(e.getKey());
                c.setConfigValue(e.getValue()[0]);
                c.setRemark(e.getValue()[1]);
                mapper.insert(c);
            }
        }
        migrateSecrets();
        reload();
    }

    public void reload() {
        cache.clear();
        for (SysConfig c : mapper.selectList(null)) cache.put(c.getConfigKey(), c.getConfigValue() == null ? "" : c.getConfigValue());
    }

    public String get(String key) { return cache.getOrDefault(key, ""); }

    /**
     * 读取敏感配置的明文：库里有（管理员在后台填写的）就解密使用；
     * 库里没有时，系统 Key 回落到环境变量 DEEPSEEK_API_KEY（只在内存中，不落库）。
     */
    public String getSecret(String key) {
        String v = get(key);
        if (v.startsWith(ENC)) {
            try { return crypto.decrypt(v.substring(ENC.length())); } catch (Exception e) { return ""; }
        }
        if ("ai.api-key".equals(key)) return envApiKey();
        return v;
    }

    public String envApiKey() { return apiKey == null ? "" : apiKey.trim(); }

    /** 后台是否单独填写过系统 Key（区别于环境变量） */
    public boolean hasStoredSecret(String key) { return get(key).startsWith(ENC); }

    /**
     * 旧版本把系统 Key 明文存在 sys_config，且启动时会把环境变量里的 Key 回填进库。这里统一迁移：
     * 与环境变量相同的明文直接清空（以环境变量为准）；其它明文加密；用旧默认根密钥加密的密文重新加密。
     */
    private void migrateSecrets() {
        for (String k : SECRET_KEYS) {
            SysConfig c = mapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, k));
            if (c == null || c.getConfigValue() == null || c.getConfigValue().isBlank()) continue;
            String v = c.getConfigValue().trim();
            String nv;
            if (v.startsWith(ENC)) {
                try { String re = crypto.reencryptIfLegacy(v.substring(ENC.length())); nv = re == null ? v : ENC + re; }
                catch (Exception e) { nv = ""; org.slf4j.LoggerFactory.getLogger(ConfigService.class).warn("系统 Key 无法解密，已清空，请在后台重新填写"); }
            } else if (v.equals(envApiKey())) {
                nv = "";
            } else {
                nv = ENC + crypto.encrypt(v);
            }
            if (!nv.equals(v)) {
                c.setConfigValue(nv);
                mapper.updateById(c);
                org.slf4j.LoggerFactory.getLogger(ConfigService.class).info("安全升级：sys_config.{} 已不再明文保存", k);
            }
        }
    }

    /** 读取 JSON 类型配置（如 ai.models / ai.price），解析失败返回原字符串 */
    public Object getJson(String key) {
        try { return new com.fasterxml.jackson.databind.ObjectMapper().readValue(get(key), Object.class); }
        catch (Exception e) { return get(key); }
    }
    public double getDouble(String key, double def) {
        try { return Double.parseDouble(get(key)); } catch (Exception e) { return def; }
    }
    public int getInt(String key, int def) {
        try { return Integer.parseInt(get(key)); } catch (Exception e) { return def; }
    }

    public List<SysConfig> list() { return mapper.selectList(null); }

    public void update(String key, String value) {
        SysConfig c = mapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        if (c == null) return;
        if (SECRET_KEYS.contains(key)) value = value == null || value.isBlank() ? "" : ENC + crypto.encrypt(value.trim());
        c.setConfigValue(value);
        mapper.updateById(c);
        reload();
    }
}
