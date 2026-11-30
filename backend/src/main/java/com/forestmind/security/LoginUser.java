package com.forestmind.security;

/** 当前登录用户（放入 SecurityContext 的 principal） */
public record LoginUser(Long id, String username, String role) {
    public boolean isAdmin() { return "ADMIN".equals(role); }
}
