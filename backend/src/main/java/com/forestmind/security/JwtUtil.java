package com.forestmind.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/** JWT 签发与校验（F1.2） */
@Component
public class JwtUtil {
    private final SecretKey key;
    private final long expireMs;

    /** 旧版本写在配置里的公开默认值：检测到就忽略，防止有人用它伪造登录令牌 */
    private static final String LEGACY_DEFAULT = "forestmind-course-design-secret-key-please-change-2026";

    public JwtUtil(@Value("${forestmind.jwt.secret:}") String secret,
                   @Value("${forestmind.jwt.key-file:${forestmind.upload-dir}/.keys/jwt.key}") String keyFile,
                   @Value("${forestmind.jwt.expire-hours}") long hours) throws Exception {
        String s = secret == null ? "" : secret.trim();
        if (s.isEmpty() || LEGACY_DEFAULT.equals(s) || s.length() < 32) {
            // 未配置 JWT_SECRET（或仍是旧默认值）时，使用数据卷内自动生成的随机密钥
            s = CryptoUtil.loadOrCreate(java.nio.file.Path.of(keyFile).toAbsolutePath());
        }
        this.key = Keys.hmacShaKeyFor(s.getBytes(StandardCharsets.UTF_8));
        this.expireMs = hours * 3600_000L;
    }

    public String create(Long userId, String username, String role) {
        Date now = new Date();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("role", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expireMs))
                .signWith(key)
                .compact();
    }

    /** 校验签名与过期时间，失败抛异常 */
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    public long expireSeconds() { return expireMs / 1000; }
}
