package com.yiqilai.volunteer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_]{4,32}", message = "用户名需为 4–32 位字母、数字或下划线") String username,
            @NotBlank @Size(min = 8, max = 64, message = "密码长度需为 8–64 位") String password,
            @NotBlank @Size(max = 40) String displayName,
            @Size(max = 20) String mobile,
            @Size(max = 40) String realName) {}

    public record LoginRequest(@NotBlank @Size(max = 64) String account, @NotBlank @Size(max = 64) String password) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record LogoutRequest(String refreshToken) {}

    public record UpdateMeRequest(@NotBlank @Size(max = 40) String displayName) {}

    public record ProfileSummary(String id, String volunteerNo, String status, long totalMinutes) {}

    public record UserView(String id, String username, String displayName, List<String> roles, ProfileView profile) {}

    public record ProfileView(String id, String volunteerNo, String realName, String mobileMasked, String skills,
                              String serviceArea, String status, long totalMinutes, String verifiedAt) {}

    public record AuthToken(String accessToken, String tokenType, long expiresIn, String refreshToken, UserView user) {}

    public record RegisterResult(UserView user) {}
}
