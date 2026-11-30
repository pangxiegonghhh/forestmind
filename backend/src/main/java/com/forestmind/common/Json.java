package com.forestmind.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.databind.SerializationFeature;

/** JSON 工具：快照序列化、模型输出解析 */
public final class Json {
    public static final ObjectMapper M = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private Json() {}

    public static String str(Object o) {
        if (o == null) return null;
        try { return M.writeValueAsString(o); } catch (Exception e) { throw new RuntimeException(e); }
    }
    public static <T> T parse(String s, Class<T> c) {
        try { return M.readValue(s, c); } catch (Exception e) { throw new RuntimeException(e); }
    }
    public static <T> T parse(String s, TypeReference<T> t) {
        try { return M.readValue(s, t); } catch (Exception e) { throw new RuntimeException(e); }
    }
    public static JsonNode tree(String s) {
        try { return M.readTree(s); } catch (Exception e) { throw new RuntimeException(e); }
    }
}
