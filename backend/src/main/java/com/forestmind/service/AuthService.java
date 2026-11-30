package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.common.BizException;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.SysUser;
import com.forestmind.mapper.SysUserMapper;
import com.forestmind.security.JwtUtil;
import com.forestmind.security.TokenStore;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AuthService {
    private static final int MAX_FAIL = 5;
    private final SysUserMapper userMapper;
    private final PasswordEncoder encoder;
    private final JwtUtil jwtUtil;
    private final TokenStore tokenStore;
    private final StringRedisTemplate redis;

    /** F1.1 注册 */
    public SysUser register(Dtos.RegisterReq req) {
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.username())) > 0)
            throw new BizException("用户名已被注册");
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getEmail, req.email())) > 0)
            throw new BizException("邮箱已被注册");
        SysUser u = new SysUser();
        u.setUsername(req.username());
        u.setEmail(req.email());
        u.setPassword(encoder.encode(req.password()));
        u.setNickname(req.nickname() == null || req.nickname().isBlank() ? req.username() : req.nickname());
        u.setRole("USER");
        u.setStatus(1);
        u.setDailyQuota(200);
        userMapper.insert(u);
        return u;
    }

    /** F1.2 登录 + F1.5 连续 5 次密码错误锁定 10 分钟 */
    public Map<String, Object> login(Dtos.LoginReq req) {
        String failKey = "login:fail:" + req.username();
        String fails = redis.opsForValue().get(failKey);
        if (fails != null && Integer.parseInt(fails) >= MAX_FAIL)
            throw new BizException(423, "密码错误次数过多，账号已锁定 10 分钟");
        SysUser u = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.username()));
        if (u == null || !encoder.matches(req.password(), u.getPassword())) {
            Long n = redis.opsForValue().increment(failKey);
            redis.expire(failKey, Duration.ofMinutes(10));
            long left = MAX_FAIL - (n == null ? 0 : n);
            throw new BizException(401, left > 0 ? "用户名或密码错误，还可尝试 " + left + " 次" : "密码错误次数过多，账号已锁定 10 分钟");
        }
        if (u.getStatus() == null || u.getStatus() == 0) throw new BizException(403, "账号已被禁用，请联系管理员");
        redis.delete(failKey);
        String token = jwtUtil.create(u.getId(), u.getUsername(), u.getRole());
        tokenStore.save(u.getId(), token);
        u.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(u);
        return Map.of("token", token, "user", u);
    }

    public void logout(Long uid) { tokenStore.remove(uid); }
}
