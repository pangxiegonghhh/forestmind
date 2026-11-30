package com.forestmind.service;

import com.forestmind.ai.*;
import com.forestmind.common.BizException;
import com.forestmind.entity.AiCallLog;
import com.forestmind.entity.SysUser;
import com.forestmind.mapper.AiCallLogMapper;
import com.forestmind.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * AI 调用网关：根据配置选择 LlmClient（策略模式），统一做配额检查（F7.5）和调用日志（F4.8）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiGateway {
    private final ConfigService config;
    private final AiCallLogMapper logMapper;
    private final SysUserMapper userMapper;
    private final StringRedisTemplate redis;
    private final com.forestmind.security.CryptoUtil crypto;
    private final PricingService pricing;
    private static final MockLlmClient MOCK = new MockLlmClient();

    /**
     * 选择模型客户端，优先级：用户自己的 API Key > 全局配置的 Key > 本地 Mock。
     * 全局 provider=mock 时仍允许用户使用自己的 Key。
     */
    private static final ThreadLocal<Boolean> FORCE_MOCK = ThreadLocal.withInitial(() -> false);

    /** 在当前线程强制使用 Mock（初始化演示数据时用，避免消耗真实 token） */
    public static void runWithMock(Runnable r) {
        FORCE_MOCK.set(true);
        try { r.run(); } finally { FORCE_MOCK.remove(); }
    }

    /** 当前生效的 DeepSeek 凭据：source = USER / GLOBAL */
    public record Credential(String apiKey, String model, String source) {}

    /** 按“用户 Key > 系统 Key”解析凭据，都没有时返回 null（使用 Mock） */
    public Credential credential(Long uid) {
        String model = config.get("ai.model");
        if (uid != null) {
            SysUser u = userMapper.selectById(uid);
            if (u != null && u.getApiKeyEnc() != null && !u.getApiKeyEnc().isBlank()) {
                try {
                    String m = u.getApiModel() == null || u.getApiModel().isBlank() ? model : u.getApiModel();
                    return new Credential(crypto.decrypt(u.getApiKeyEnc()), m, "USER");
                } catch (Exception e) {
                    log.warn("用户 {} 的 API Key 无法解密，改用系统配置", uid);
                }
            }
        }
        String key = config.getSecret("ai.api-key");
        if (!"mock".equalsIgnoreCase(config.get("ai.provider")) && key != null && !key.isBlank()) {
            return new Credential(key, model, "GLOBAL");
        }
        return null;
    }

    public LlmClient client(Long uid) {
        if (FORCE_MOCK.get()) return MOCK;
        Credential c = credential(uid);
        if (c == null) return MOCK;
        return new OpenAiCompatibleClient(config.get("ai.base-url"), c.apiKey(), c.model(), thinkingDisabled());
    }

    private boolean thinkingDisabled() {
        return !"enabled".equalsIgnoreCase(config.get("ai.thinking")) && config.get("ai.base-url").contains("deepseek");
    }

    /** 当前用户实际生效的模型来源：USER / GLOBAL / MOCK */
    public String sourceOf(Long uid) {
        Credential c = credential(uid);
        return c == null ? "MOCK" : c.source();
    }

    /** “测试连接”：用给定 Key 发一条极短的请求，花费同样记入调用日志 */
    public Map<String, Object> testKey(Long uid, String apiKey, String model) {
        String m = model == null || model.isBlank() ? config.get("ai.model") : model;
        long t0 = System.currentTimeMillis();
        AiCallLog lg = new AiCallLog();
        lg.setUserId(uid); lg.setBizType("TEST"); lg.setModel(m);
        try {
            LlmResult r = new OpenAiCompatibleClient(config.get("ai.base-url"), apiKey, m, thinkingDisabled())
                    .chat(new LlmRequest("TEST", List.of(new LlmRequest.Msg("user", "请只回复：OK")), false, Map.of()));
            fill(lg, r);
            return Map.of("ok", true, "model", m, "latencyMs", System.currentTimeMillis() - t0, "reply", r.content().trim(),
                    "cost", lg.getCost());
        } catch (Exception e) {
            lg.setSuccess(0); lg.setErrorMsg(cut(String.valueOf(e.getMessage())));
            return Map.of("ok", false, "model", m, "latencyMs", System.currentTimeMillis() - t0, "error", String.valueOf(e.getMessage()));
        } finally {
            lg.setLatencyMs((int) (System.currentTimeMillis() - t0));
            save(lg);
        }
    }

    /** 记录一次文件解析 / OCR 调用（按页计费） */
    public void logOcr(Long uid, Long projectId, Long bizId, int pages, int inTokens, int outTokens, long latencyMs, String error) {
        AiCallLog lg = new AiCallLog();
        lg.setUserId(uid); lg.setProjectId(projectId); lg.setBizType("OCR"); lg.setBizId(bizId); lg.setModel("deepseek-ocr");
        lg.setPromptTokens(inTokens); lg.setCompletionTokens(outTokens); lg.setCacheHitTokens(0);
        lg.setSuccess(error == null ? 1 : 0); lg.setErrorMsg(error == null ? null : cut(error));
        lg.setCost(error == null ? pricing.ocrCost(pages) : java.math.BigDecimal.ZERO);
        lg.setLatencyMs((int) latencyMs);
        save(lg);
    }

    private void fill(AiCallLog lg, LlmResult r) {
        lg.setModel(r.model());
        lg.setPromptTokens(r.promptTokens()); lg.setCompletionTokens(r.completionTokens());
        lg.setCacheHitTokens(r.cacheHitTokens()); lg.setCost(pricing.chatCost(r)); lg.setSuccess(1);
    }

    private void save(AiCallLog lg) {
        try { logMapper.insert(lg); } catch (Exception ex) { log.warn("写调用日志失败", ex); }
    }

    private static String cut(String m) { return m.length() > 480 ? m.substring(0, 480) : m; }

    public static LlmRequest request(String task, String userPrompt, boolean json, Map<String, Object> data) {
        return new LlmRequest(task, List.of(new LlmRequest.Msg("system", PromptTemplates.SYSTEM),
                new LlmRequest.Msg("user", userPrompt)), json, data);
    }

    public LlmResult call(Long uid, Long projectId, String bizType, Long bizId, LlmRequest req) {
        return invoke(uid, projectId, bizType, bizId, req, null);
    }

    public LlmResult stream(Long uid, Long projectId, String bizType, Long bizId, LlmRequest req, Consumer<String> onDelta) {
        return invoke(uid, projectId, bizType, bizId, req, onDelta);
    }

    private LlmResult invoke(Long uid, Long projectId, String bizType, Long bizId, LlmRequest req, Consumer<String> onDelta) {
        checkQuota(uid);
        LlmClient c = client(uid);
        long t0 = System.currentTimeMillis();
        AiCallLog lg = new AiCallLog();
        lg.setUserId(uid); lg.setProjectId(projectId); lg.setBizType(bizType); lg.setBizId(bizId); lg.setModel(c.name());
        try {
            LlmResult r = onDelta == null ? c.chat(req) : c.chatStream(req, onDelta);
            fill(lg, r);
            return r;
        } catch (RuntimeException e) {
            lg.setSuccess(0); lg.setPromptTokens(0); lg.setCompletionTokens(0); lg.setCost(java.math.BigDecimal.ZERO);
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            lg.setErrorMsg(cut(m));
            throw e;
        } finally {
            lg.setLatencyMs((int) (System.currentTimeMillis() - t0));
            save(lg);
        }
    }

    /** 每日调用上限：ai:quota:{userId}:{date} */
    private void checkQuota(Long uid) {
        if (uid == null) return;
        String key = "ai:quota:" + uid + ":" + LocalDate.now();
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1) redis.expire(key, Duration.ofDays(2));
        SysUser u = userMapper.selectById(uid);
        int quota = u == null || u.getDailyQuota() == null ? 200 : u.getDailyQuota();
        if (n != null && n > quota) throw new BizException(429, "今日 AI 调用次数已达上限（" + quota + " 次）");
    }

    public int usedToday(Long uid) {
        String v = redis.opsForValue().get("ai:quota:" + uid + ":" + LocalDate.now());
        return v == null ? 0 : Integer.parseInt(v);
    }
}
