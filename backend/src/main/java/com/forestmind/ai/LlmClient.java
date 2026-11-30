package com.forestmind.ai;

import java.util.function.Consumer;

/**
 * 大模型客户端抽象（策略模式）。
 * 不同供应商（DeepSeek、通义千问、本地 Mock）各自实现，业务层只依赖本接口。
 */
public interface LlmClient {
    /** 一次性返回完整结果 */
    LlmResult chat(LlmRequest req);

    /** 流式返回，每收到一段文本调用一次 onDelta，最后返回完整结果 */
    LlmResult chatStream(LlmRequest req, Consumer<String> onDelta);

    String name();
}
