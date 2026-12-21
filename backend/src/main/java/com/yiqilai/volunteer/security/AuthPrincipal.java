package com.yiqilai.volunteer.security;

import java.util.List;

public record AuthPrincipal(long userId, String username, String displayName, List<String> roles) {
    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }
}
