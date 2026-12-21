package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.dto.AttendanceDtos.AppointmentItem;
import com.yiqilai.volunteer.entity.Registration;
import com.yiqilai.volunteer.security.AuthPrincipal;
import com.yiqilai.volunteer.security.CurrentUser;
import com.yiqilai.volunteer.service.RegistrationService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1")
public class RegistrationController {
    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    public record RegistrationView(String id, String registrationNo, String activityId, String volunteerId,
                                   String status, String source, Instant registeredAt) {
        public static RegistrationView of(Registration r) {
            return new RegistrationView(String.valueOf(r.getId()), r.getRegistrationNo(), String.valueOf(r.getActivityId()),
                    String.valueOf(r.getVolunteerId()), r.getStatus(), r.getSource(), r.getRegisteredAt());
        }
    }

    public record CancelBody(String reason) {}

    @PostMapping("/activities/{activityId}/registrations")
    @PreAuthorize("hasRole('VOLUNTEER')")
    public ApiResponse<RegistrationView> register(@PathVariable long activityId,
                                                  @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.length() < 8 || idempotencyKey.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少有效的 Idempotency-Key 请求头（8–64 个字符）");
        }
        Registration r = registrationService.register(CurrentUser.id(), activityId, "WEB", idempotencyKey);
        return ApiResponse.ok(RegistrationView.of(r));
    }

    @GetMapping("/me/registrations")
    public ApiResponse<PageResult<AppointmentItem>> mine(@RequestParam(required = false) String status,
                                                         @RequestParam(required = false) Long activityId,
                                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                         @RequestParam(defaultValue = "1") int page,
                                                         @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(registrationService.listMine(CurrentUser.id(), status, activityId, from, to, page, size));
    }

    @PostMapping("/registrations/{registrationId}/cancel")
    public ApiResponse<RegistrationView> cancel(@PathVariable long registrationId,
                                                @RequestBody(required = false) CancelBody body) {
        AuthPrincipal p = CurrentUser.get();
        Registration r = registrationService.cancel(p.userId(), registrationId, body == null ? null : body.reason());
        return ApiResponse.ok(RegistrationView.of(r));
    }
}
