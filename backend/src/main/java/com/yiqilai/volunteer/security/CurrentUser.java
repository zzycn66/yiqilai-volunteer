package com.yiqilai.volunteer.security;

import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentUser {
    private CurrentUser() {}

    public static AuthPrincipal get() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof AuthPrincipal p) return p;
        throw new BusinessException(ErrorCode.AUTH_REQUIRED);
    }

    public static long id() {
        return get().userId();
    }

    public static boolean isAdmin() {
        return get().hasRole("ADMIN");
    }
}
