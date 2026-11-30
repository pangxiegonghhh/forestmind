package com.forestmind.ai;

/** 模型调用结果；cacheHitTokens 为输入中命中缓存的 token 数（DeepSeek 按更低单价计费） */
public record LlmResult(String content, String model, int promptTokens, int completionTokens, int cacheHitTokens) {
    public LlmResult(String content, String model, int promptTokens, int completionTokens) {
        this(content, model, promptTokens, completionTokens, 0);
    }
}
