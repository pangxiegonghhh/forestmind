package com.forestmind.controller;

import com.forestmind.common.Result;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.SysUser;
import com.forestmind.security.SecurityUtils;
import com.forestmind.service.AuthService;
import com.forestmind.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;
    private final UserService userService;

    @PostMapping("/register")
    public Result<SysUser> register(@Valid @RequestBody Dtos.RegisterReq req) { return Result.ok(authService.register(req)); }

    @PostMapping("/login")
    public Result<Map<String, Object>> login(@Valid @RequestBody Dtos.LoginReq req) { return Result.ok(authService.login(req)); }

    @PostMapping("/logout")
    public Result<Void> logout() { authService.logout(SecurityUtils.uid()); return Result.ok(); }

    @GetMapping("/me")
    public Result<SysUser> me() { return Result.ok(userService.get(SecurityUtils.uid())); }
}
