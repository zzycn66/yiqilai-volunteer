package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.security.CurrentUser;
import com.yiqilai.volunteer.service.AdminService;
import com.yiqilai.volunteer.service.AdminService.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {
    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    public record StatusRequest(@NotBlank @Size(max = 64) String status, @Size(max = 500) String reason) {}

    @GetMapping("/volunteers")
    public ApiResponse<PageResult<AdminVolunteerItem>> volunteers(@RequestParam(required = false) String status,
                                                                  @RequestParam(required = false) String keyword,
                                                                  @RequestParam(defaultValue = "1") int page,
                                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.listVolunteers(status, keyword, page, size));
    }

    @PostMapping("/volunteers/{profileId}/verify")
    public ApiResponse<AdminVolunteerItem> verify(@PathVariable long profileId) {
        return ApiResponse.ok(adminService.verify(CurrentUser.id(), profileId));
    }

    @PostMapping("/volunteers/{profileId}/status")
    public ApiResponse<AdminVolunteerItem> changeStatus(@PathVariable long profileId, @Valid @RequestBody StatusRequest req) {
        String target = req.status() == null ? "" : req.status().trim();
        if (!"ACTIVE".equals(target) && !"SUSPENDED".equals(target)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "目标状态只能是 ACTIVE 或 SUSPENDED");
        }
        if (req.reason() == null || req.reason().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "变更档案状态必须填写原因");
        }
        return ApiResponse.ok(adminService.changeStatus(CurrentUser.id(), profileId, target, req.reason().trim()));
    }

    @GetMapping("/users")
    public ApiResponse<PageResult<AdminUserItem>> users(@RequestParam(required = false) String keyword,
                                                        @RequestParam(required = false) String status,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.listUsers(keyword, status, page, size));
    }

    @PostMapping("/users/{userId}/disable")
    public ApiResponse<AdminUserItem> disableUser(@PathVariable long userId) {
        return ApiResponse.ok(adminService.disableUser(CurrentUser.id(), userId));
    }

    @GetMapping("/audit-logs")
    public ApiResponse<PageResult<AdminAuditItem>> auditLogs(@RequestParam(required = false) String action,
                                                             @RequestParam(required = false) String resourceType,
                                                             @RequestParam(required = false) String resourceId,
                                                             @RequestParam(required = false) Long actorUserId,
                                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.listAuditLogs(action, resourceType, resourceId, actorUserId, from, to, page, size));
    }
}
