package com.forestmind.ws;

import com.forestmind.common.Json;
import com.forestmind.security.JwtUtil;
import com.forestmind.security.TokenStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/** 解析进度推送（F4.6）：连接地址 /ws/notify?token=xxx */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotifyHandler extends TextWebSocketHandler {
    private final JwtUtil jwtUtil;
    private final TokenStore tokenStore;
    private final Map<Long, Set<WebSocketSession>> sessions = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession s) throws Exception {
        String token = UriComponentsBuilder.fromUri(s.getUri()).build().getQueryParams().getFirst("token");
        try {
            Long uid = Long.valueOf(jwtUtil.parse(token).getSubject());
            if (!tokenStore.valid(uid, token)) throw new IllegalStateException();
            s.getAttributes().put("uid", uid);
            sessions.computeIfAbsent(uid, k -> new CopyOnWriteArraySet<>()).add(s);
        } catch (Exception e) {
            s.close(CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession s, CloseStatus status) {
        Object uid = s.getAttributes().get("uid");
        if (uid != null) {
            Set<WebSocketSession> set = sessions.get(uid);
            if (set != null) set.remove(s);
        }
    }

    /** 向某个用户的所有连接推送消息 */
    public void send(Long uid, String type, Object data) {
        Set<WebSocketSession> set = sessions.get(uid);
        if (set == null || set.isEmpty()) return;
        String text = Json.str(Map.of("type", type, "data", data));
        for (WebSocketSession s : set) {
            try {
                synchronized (s) { if (s.isOpen()) s.sendMessage(new TextMessage(text)); }
            } catch (Exception e) {
                log.warn("WebSocket 推送失败: {}", e.getMessage());
            }
        }
    }
}
