package com.forestmind.ai;

import java.util.List;
import java.util.Map;

/**
 * 一次大模型调用请求。
 * messages 是真正发送给模型的对话；task + data 是同一份输入的结构化形式，
 * 只给 MockLlmClient 用来在没有 API Key 时模拟输出。
 */
public record LlmRequest(String task, List<Msg> messages, boolean jsonMode, Map<String, Object> data) {
    public record Msg(String role, String content) {}
}
