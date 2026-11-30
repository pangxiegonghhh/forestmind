package com.forestmind.controller;

import com.forestmind.common.PageResult;
import com.forestmind.common.Result;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.SysConfig;
import com.forestmind.entity.SysUser;
import com.forestmind.security.CryptoUtil;
import com.forestmind.security.SecurityUtils;
import com.forestmind.service.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** M7 管理后台（SecurityConfig 已限定 ADMIN 角色） */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {
    private final UserService userService;
    private final AdminService adminService;
    private final ConfigService configService;
    private final AiGateway aiGateway;

    @GetMapping("/users")
    public Result<PageResult<SysUser>> users(@RequestParam(required = false) String keyword,
                                             @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int size) {
        return Result.ok(userService.page(keyword, page, size));
    }

    @PutMapping("/users/{id}")
    public Result<Void> updateUser(@PathVariable Long id, @RequestBody Dtos.UserAdminReq req) {
        userService.adminUpdate(SecurityUtils.uid(), id, req); return Result.ok();
    }

    @PostMapping("/users/{id}/reset-password")
    public Result<String> reset(@PathVariable Long id) { return Result.ok(userService.resetPassword(id)); }

    @GetMapping("/stats")
    public Result<Map<String, Object>> stats(@RequestParam(defaultValue = "14") int days) {
        return Result.ok(adminService.stats(Math.max(1, Math.min(days, 90))));
    }

    @GetMapping("/overview")
    public Result<Map<String, Object>> overview() { return Result.ok(adminService.overview()); }

    @GetMapping("/configs")
    public Result<List<SysConfig>> configs() {
        List<SysConfig> list = configService.list();
        // 敏感配置只返回脱敏值；另附一条只读的“环境变量 Key”状态，供页面提示
        list.forEach(c -> { if (ConfigService.SECRET_KEYS.contains(c.getConfigKey()))
            c.setConfigValue(configService.hasStoredSecret(c.getConfigKey()) ? CryptoUtil.mask(configService.getSecret(c.getConfigKey())) : ""); });
        SysConfig env = new SysConfig();
        env.setConfigKey("ai.api-key.env");
        env.setConfigValue(CryptoUtil.mask(configService.envApiKey()));
        env.setRemark("环境变量 DEEPSEEK_API_KEY（只读）");
        list.add(env);
        return Result.ok(list);
    }

    @PutMapping("/configs")
    public Result<Void> updateConfig(@Valid @RequestBody Dtos.ConfigReq req) {
        // 前端回传脱敏值时说明未修改 Key
        if ("ai.api-key".equals(req.key()) && req.value() != null && req.value().contains("****")) return Result.ok();
        configService.update(req.key(), req.value());
        return Result.ok();
    }

    @PostMapping("/configs/test")
    public Result<Map<String, Object>> test() {
        String key = configService.getSecret("ai.api-key");
        if (key == null || key.isBlank()) return Result.ok(Map.of("ok", false, "error", "尚未配置全局 API Key，当前使用 Mock 模型"));
        return Result.ok(aiGateway.testKey(SecurityUtils.uid(), key, configService.get("ai.model")));
    }
}
