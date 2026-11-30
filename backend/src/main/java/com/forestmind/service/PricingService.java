package com.forestmind.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.forestmind.ai.LlmResult;
import com.forestmind.common.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * 按 DeepSeek 官方计费规则计算每次调用的花费：费用 = token 用量 × 模型单价。
 * 单价（元/百万 tokens）配置在 sys_config 的 ai.price 中，填的是高峰时段价格；
 * 北京时间工作日 9:00-12:00、14:00-18:00 为高峰，其余时段乘以 ai.price.offpeak（默认 0.5）。
 * 法定节假日无法自动判断，按工作日处理，可能略微高估。
 */
@Service
@RequiredArgsConstructor
public class PricingService {
    private static final ZoneId BJ = ZoneId.of("Asia/Shanghai");
    private final ConfigService config;

    public boolean isPeak(ZonedDateTime t) {
        if (t.getDayOfWeek() == DayOfWeek.SATURDAY || t.getDayOfWeek() == DayOfWeek.SUNDAY) return false;
        LocalTime x = t.toLocalTime();
        return (!x.isBefore(LocalTime.of(9, 0)) && x.isBefore(LocalTime.of(12, 0)))
                || (!x.isBefore(LocalTime.of(14, 0)) && x.isBefore(LocalTime.of(18, 0)));
    }

    public boolean isPeakNow() { return isPeak(ZonedDateTime.now(BJ)); }

    /** 计算一次对话调用的费用（元）；Mock 模型返回 0 */
    public BigDecimal chatCost(LlmResult r) {
        if (r == null || r.model() == null || r.model().startsWith("mock")) return BigDecimal.ZERO;
        JsonNode p = priceOf(r.model());
        if (p == null) return BigDecimal.ZERO;
        double factor = isPeakNow() ? 1.0 : config.getDouble("ai.price.offpeak", 0.5);
        int hit = Math.max(0, Math.min(r.cacheHitTokens(), r.promptTokens()));
        int miss = r.promptTokens() - hit;
        double yuan = (hit * p.path("hit").asDouble() + miss * p.path("miss").asDouble()
                + r.completionTokens() * p.path("out").asDouble()) / 1_000_000.0 * factor;
        return BigDecimal.valueOf(yuan).setScale(6, RoundingMode.HALF_UP);
    }

    /** 文件解析 / OCR：每页单价（默认 1.5 元 / 1000 页） */
    public BigDecimal ocrCost(int pages) {
        double perPage = config.getDouble("ai.ocr.price-per-page", 0.0015);
        return BigDecimal.valueOf(pages * perPage).setScale(6, RoundingMode.HALF_UP);
    }

    private JsonNode priceOf(String model) {
        try {
            JsonNode all = Json.tree(config.get("ai.price"));
            if (all.has(model)) return all.get(model);
            // 旧模型名 deepseek-v4-flash 等由 Flash 提供服务并按 Flash 计费
            if (model.contains("flash") && all.has("deepseek-flash")) return all.get("deepseek-flash");
            if (model.contains("pro") && all.has("deepseek-v4-pro")) return all.get("deepseek-v4-pro");
            return all.has("deepseek-flash") ? all.get("deepseek-flash") : null;
        } catch (Exception e) {
            return null;
        }
    }
}
