package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.dto.AuthDtos.*;
import com.yiqilai.volunteer.security.CurrentUser;
import com.yiqilai.volunteer.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/auth/register")
    public ApiResponse<RegisterResult> register(@Valid @RequestBody RegisterRequest req) {
        return ApiResponse.ok(authService.register(req));
    }

    @PostMapping("/auth/login")
    public ApiResponse<AuthToken> login(@Valid @RequestBody LoginRequest req) {
        return ApiResponse.ok(authService.login(req));
    }

    @PostMapping("/auth/refresh")
    public ApiResponse<AuthToken> refresh(@Valid @RequestBody RefreshRequest req) {
        return ApiResponse.ok(authService.refresh(req.refreshToken()));
    }

    @PostMapping("/auth/logout")
    public ApiResponse<Object> logout(@RequestBody(required = false) LogoutRequest req) {
        authService.logout(CurrentUser.id(), req == null ? null : req.refreshToken());
        return ApiResponse.ok(null);
    }

    @GetMapping("/users/me")
    public ApiResponse<UserView> me() {
        return ApiResponse.ok(authService.me(CurrentUser.id()));
    }

    @PatchMapping("/users/me")
    public ApiResponse<UserView> updateMe(@Valid @RequestBody UpdateMeRequest req) {
        return ApiResponse.ok(authService.updateMe(CurrentUser.id(), req));
    }
}
