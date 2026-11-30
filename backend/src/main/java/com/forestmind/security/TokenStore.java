package com.forestmind.security;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Redis 会话：login:token:{userId}，退出或禁用用户时删除即可让 JWT 立即失效 */
@Component
@RequiredArgsConstructor
public class TokenStore {
    private final StringRedisTemplate redis;
    private final JwtUtil jwtUtil;

    private String key(Long uid) { return "login:token:" + uid; }

    public void save(Long uid, String token) {
        redis.opsForValue().set(key(uid), token, Duration.ofSeconds(jwtUtil.expireSeconds()));
    }
    public boolean valid(Long uid, String token) {
        return token.equals(redis.opsForValue().get(key(uid)));
    }
    public void remove(Long uid) { redis.delete(key(uid)); }
}
