package com.forestmind.controller;

import com.forestmind.common.Result;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.SysUser;
import com.forestmind.security.SecurityUtils;
import com.forestmind.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 个人设置：资料、密码、个人 DeepSeek API Key */
@RestController
@RequestMapping("/api/users/me")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @PutMapping
    public Result<SysUser> profile(@Valid @RequestBody Dtos.ProfileReq req) { return Result.ok(userService.updateProfile(SecurityUtils.uid(), req)); }

    /** 上传头像：前端弹出文件管理器选择本地图片 */
    @PostMapping("/avatar")
    public Result<SysUser> avatar(@RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
        return Result.ok(userService.uploadAvatar(SecurityUtils.uid(), file));
    }

    @PutMapping("/password")
    public Result<Void> password(@Valid @RequestBody Dtos.PasswordReq req) { userService.changePassword(SecurityUtils.uid(), req); return Result.ok(); }

    @GetMapping("/ai")
    public Result<Map<String, Object>> ai() { return Result.ok(userService.aiSetting(SecurityUtils.uid())); }

    @PutMapping("/ai")
    public Result<Map<String, Object>> saveAi(@RequestBody Map<String, String> body) {
        userService.saveApiKey(SecurityUtils.uid(), body.get("apiKey"), body.get("model"));
        return Result.ok(userService.aiSetting(SecurityUtils.uid()));
    }

    @DeleteMapping("/ai")
    public Result<Map<String, Object>> clearAi() {
        userService.clearApiKey(SecurityUtils.uid());
        return Result.ok(userService.aiSetting(SecurityUtils.uid()));
    }

    @PostMapping("/ai/test")
    public Result<Map<String, Object>> testAi(@RequestBody Map<String, String> body) {
        return Result.ok(userService.testApiKey(SecurityUtils.uid(), body.get("apiKey"), body.get("model")));
    }

}
