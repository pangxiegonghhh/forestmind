package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.forestmind.common.BizException;
import com.forestmind.common.PageResult;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import com.forestmind.security.CryptoUtil;
import com.forestmind.security.TokenStore;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;

/** 个人信息、个人 API Key；用户管理 */
@Service
@RequiredArgsConstructor
public class UserService {
    private final SysUserMapper userMapper;
    private final PasswordEncoder encoder;
    private final TokenStore tokenStore;
    private final CryptoUtil crypto;
    private final AiGateway ai;
    private final ConfigService config;
    private final AiCallLogMapper logMapper;
    private final FileService fileService;

    public SysUser uploadAvatar(Long uid, org.springframework.web.multipart.MultipartFile file) {
        SysUser u = get(uid);
        u.setAvatar(fileService.saveAvatar(file));
        userMapper.updateById(u);
        return u;
    }

    public SysUser get(Long uid) {
        SysUser u = userMapper.selectById(uid);
        if (u == null) throw BizException.notFound("用户");
        return u;
    }

    public SysUser updateProfile(Long uid, Dtos.ProfileReq req) {
        SysUser u = get(uid);
        if (req.nickname() != null && !req.nickname().isBlank()) u.setNickname(req.nickname().trim());
        if (req.avatar() != null) u.setAvatar(req.avatar());
        userMapper.updateById(u);
        return u;
    }

    public void changePassword(Long uid, Dtos.PasswordReq req) {
        SysUser u = get(uid);
        if (req.oldPassword() == null || !encoder.matches(req.oldPassword(), u.getPassword())) throw new BizException("原密码不正确");
        if (encoder.matches(req.newPassword(), u.getPassword())) throw new BizException("新密码不能和原密码相同");
        u.setPassword(encoder.encode(req.newPassword()));
        userMapper.updateById(u);
        tokenStore.remove(uid); // 修改密码后需重新登录
    }

    // ---------- 个人 DeepSeek API Key ----------
    public Map<String, Object> aiSetting(Long uid) {
        SysUser u = get(uid);
        Map<String, Object> m = new LinkedHashMap<>();
        boolean has = u.getApiKeyEnc() != null && !u.getApiKeyEnc().isBlank();
        String masked = "";
        if (has) { try { masked = CryptoUtil.mask(crypto.decrypt(u.getApiKeyEnc())); } catch (Exception e) { masked = "（无法解密，请重新填写）"; } }
        m.put("hasKey", has);
        m.put("maskedKey", masked);
        m.put("model", u.getApiModel() == null ? "" : u.getApiModel());
        m.put("defaultModel", config.get("ai.model"));
        m.put("baseUrl", config.get("ai.base-url"));
        m.put("source", ai.sourceOf(uid));
        m.put("usedToday", ai.usedToday(uid));
        m.put("models", config.getJson("ai.models"));
        LocalDate today = LocalDate.now();
        m.put("costToday", logMapper.userCost(uid, today.atStartOfDay()));
        m.put("costMonth", logMapper.userCost(uid, today.withDayOfMonth(1).atStartOfDay()));
        m.put("costTotal", logMapper.userCost(uid, java.time.LocalDateTime.of(2000, 1, 1, 0, 0)));
        m.put("recent", logMapper.userRecent(uid));
        m.put("price", config.getJson("ai.price"));
        m.put("offpeakFactor", config.get("ai.price.offpeak"));
        m.put("ocrPricePerPage", config.get("ai.ocr.price-per-page"));
        m.put("dailyQuota", u.getDailyQuota());
        return m;
    }

    public void saveApiKey(Long uid, String apiKey, String model) {
        SysUser u = get(uid);
        if (apiKey != null && !apiKey.isBlank()) {
            String k = apiKey.trim();
            if (k.length() < 10 || k.length() > 200) throw new BizException("API Key 格式不正确");
            u.setApiKeyEnc(crypto.encrypt(k));
        }
        u.setApiModel(model == null || model.isBlank() ? null : model.trim());
        userMapper.updateById(u);
    }

    public void clearApiKey(Long uid) {
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>().eq(SysUser::getId, uid)
                .set(SysUser::getApiKeyEnc, null).set(SysUser::getApiModel, null));
    }

    /** 测试连接：传了新 Key 就测新 Key，否则测已保存的 Key */
    public Map<String, Object> testApiKey(Long uid, String apiKey, String model) {
        String k = apiKey;
        if (k == null || k.isBlank()) {
            SysUser u = get(uid);
            if (u.getApiKeyEnc() == null || u.getApiKeyEnc().isBlank()) throw new BizException("请先输入 API Key");
            k = crypto.decrypt(u.getApiKeyEnc());
            if (model == null || model.isBlank()) model = u.getApiModel();
        }
        return ai.testKey(uid, k.trim(), model);
    }

    // ---------- 管理员：用户管理 ----------
    public PageResult<SysUser> page(String keyword, int page, int size) {
        LambdaQueryWrapper<SysUser> q = new LambdaQueryWrapper<SysUser>().orderByAsc(SysUser::getId);
        if (keyword != null && !keyword.isBlank())
            q.and(w -> w.like(SysUser::getUsername, keyword).or().like(SysUser::getEmail, keyword).or().like(SysUser::getNickname, keyword));
        return PageResult.of(userMapper.selectPage(new Page<>(page, size), q));
    }

    public void adminUpdate(Long operatorId, Long id, Dtos.UserAdminReq req) {
        SysUser u = get(id);
        if (id.equals(operatorId) && (Integer.valueOf(0).equals(req.status()) || "USER".equals(req.role())))
            throw new BizException("不能禁用自己或取消自己的管理员身份");
        if (req.status() != null) {
            u.setStatus(req.status());
            if (req.status() == 0) tokenStore.remove(id); // 禁用后立即踢下线
        }
        if (req.role() != null) {
            if (!List.of("USER", "ADMIN").contains(req.role())) throw new BizException("角色不合法");
            if (!req.role().equals(u.getRole())) tokenStore.remove(id);
            u.setRole(req.role());
        }
        if (req.dailyQuota() != null) u.setDailyQuota(Math.max(0, req.dailyQuota()));
        userMapper.updateById(u);
    }

    public String resetPassword(Long id) {
        SysUser u = get(id);
        String pwd = "fm" + (100000 + new Random().nextInt(900000));
        u.setPassword(encoder.encode(pwd));
        userMapper.updateById(u);
        tokenStore.remove(id);
        return pwd;
    }
}
