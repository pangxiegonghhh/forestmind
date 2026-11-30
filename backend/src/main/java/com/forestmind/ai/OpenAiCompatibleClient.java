package com.forestmind.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.forestmind.common.Json;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** 兼容 OpenAI Chat Completions 格式的客户端，适用于 DeepSeek、通义千问（compatible-mode）、Moonshot 等 */
public class OpenAiCompatibleClient implements LlmClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final boolean disableThinking;

    public OpenAiCompatibleClient(String baseUrl, String apiKey, String model) {
        this(baseUrl, apiKey, model, false);
    }

    /** disableThinking=true 时关闭 DeepSeek 的思考模式：信息提取这类结构化任务更快、更省 token */
    public OpenAiCompatibleClient(String baseUrl, String apiKey, String model, boolean disableThinking) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.disableThinking = disableThinking;
    }

    private HttpRequest build(LlmRequest req, boolean stream) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("messages", req.messages());
        body.put("temperature", 0.3);
        body.put("stream", stream);
        if (req.jsonMode()) body.put("response_format", Map.of("type", "json_object"));
        if (disableThinking) body.put("thinking", Map.of("type", "disabled"));
        if (stream) body.put("stream_options", Map.of("include_usage", true));
        return HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(Json.str(body), StandardCharsets.UTF_8))
                .build();
    }

    @Override
    public LlmResult chat(LlmRequest req) {
        try {
            HttpResponse<String> resp = HTTP.send(build(req, false), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200) throw new IllegalStateException("模型接口返回 " + resp.statusCode() + "：" + cut(resp.body()));
            JsonNode n = Json.tree(resp.body());
            String content = n.path("choices").path(0).path("message").path("content").asText();
            JsonNode u = n.path("usage");
            return new LlmResult(content, model, u.path("prompt_tokens").asInt(), u.path("completion_tokens").asInt(),
                    u.path("prompt_cache_hit_tokens").asInt(0));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("调用模型失败：" + e.getMessage(), e);
        }
    }

    @Override
    public LlmResult chatStream(LlmRequest req, Consumer<String> onDelta) {
        try {
            HttpResponse<java.io.InputStream> resp = HTTP.send(build(req, true), HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException("模型接口返回 " + resp.statusCode() + "：" + cut(new String(resp.body().readAllBytes(), StandardCharsets.UTF_8)));
            }
            StringBuilder all = new StringBuilder();
            int pt = 0, ct = 0, hit = 0;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.equals("[DONE]")) break;
                    JsonNode n = Json.tree(data);
                    String d = n.path("choices").path(0).path("delta").path("content").asText("");
                    if (!d.isEmpty()) { all.append(d); onDelta.accept(d); }
                    if (n.hasNonNull("usage")) {
                        pt = n.path("usage").path("prompt_tokens").asInt();
                        ct = n.path("usage").path("completion_tokens").asInt();
                        hit = n.path("usage").path("prompt_cache_hit_tokens").asInt(0);
                    }
                }
            }
            return new LlmResult(all.toString(), model, pt, ct, hit);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("调用模型失败：" + e.getMessage(), e);
        }
    }

    private static String cut(String s) { return s == null ? "" : s.length() > 200 ? s.substring(0, 200) : s; }

    @Override
    public String name() { return model; }
}
