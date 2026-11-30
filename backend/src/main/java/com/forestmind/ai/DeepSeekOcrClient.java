package com.forestmind.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.forestmind.common.Json;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

/**
 * DeepSeek 文件解析 / OCR API：POST {base}/v1/tools/ocr，multipart 字段 purpose（必须在 file 之前）和 file。
 * 支持 PDF、Word、PPT 以及 PNG/JPEG/WebP 等图片，按页计费（官方价 1.5 元 / 1000 页）。
 * 识别期间服务端会先发送换行符保持连接，最后返回一个 JSON。
 */
public class DeepSeekOcrClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final String endpoint;
    private final String apiKey;

    public record OcrResult(String text, int pages, int inputTokens, int outputTokens) {}

    public DeepSeekOcrClient(String baseUrl, String apiKey) {
        String root = baseUrl.replaceAll("/+$", "").replaceAll("/v1$", "");
        this.endpoint = root + "/v1/tools/ocr";
        this.apiKey = apiKey;
    }

    public OcrResult recognize(Path file, String fileName) {
        try {
            String boundary = "----ForestMind" + UUID.randomUUID();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            String safeName = fileName.replace("\"", "");
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\ntext_recognition\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + safeName
                    + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(Files.readAllBytes(file));
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(200))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String raw = resp.body() == null ? "" : resp.body().trim();
            if (resp.statusCode() != 200) throw new IllegalStateException("文件解析接口返回 " + resp.statusCode() + "：" + cut(raw));
            JsonNode n = Json.tree(raw);
            if (n.has("error")) throw new IllegalStateException("文件解析失败：" + n.path("error").path("message").asText());
            StringBuilder sb = new StringBuilder();
            for (JsonNode page : n.path("pages")) {
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(page.path("text").asText(""));
            }
            JsonNode u = n.path("usage");
            return new OcrResult(sb.toString().trim(), n.path("page_count").asInt(n.path("pages").size()),
                    u.path("input_tokens").asInt(0), u.path("output_tokens").asInt(0));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("文件解析失败：" + e.getMessage(), e);
        }
    }

    private static String cut(String s) { return s.length() > 200 ? s.substring(0, 200) : s; }
}
