package com.forestmind.security;

import com.forestmind.common.BizException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {
    private SecurityUtils() {}

    public static LoginUser current() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !(a.getPrincipal() instanceof LoginUser u)) throw new BizException(401, "未登录");
        return u;
    }
    public static Long uid() { return current().id(); }
}
