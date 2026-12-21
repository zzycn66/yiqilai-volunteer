package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.dto.AttendanceDtos.*;
import com.yiqilai.volunteer.security.AuthPrincipal;
import com.yiqilai.volunteer.security.CurrentUser;
import com.yiqilai.volunteer.service.AttendanceService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class AttendanceController {
    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping("/activities/{activityId}/check-in")
    public ResponseEntity<ApiResponse<CheckInView>> checkIn(@PathVariable long activityId) {
        AttendanceService.CheckInResult result = attendanceService.checkIn(CurrentUser.id(), activityId, "WEB");
        AttendanceView v = result.attendance();
        CheckInView view = new CheckInView(v.id(), v.registrationId(), v.activityId(), v.status(), v.checkInAt(),
                v.checkOutAt(), v.checkinSource());
        return ResponseEntity.status(result.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(ApiResponse.ok(view));
    }

    @PostMapping("/activities/{activityId}/check-out")
    public ApiResponse<CheckOutResult> checkOut(@PathVariable long activityId) {
        return ApiResponse.ok(attendanceService.checkOut(CurrentUser.id(), activityId, "WEB"));
    }

    @GetMapping("/me/service-records")
    public ApiResponse<PageResult<ServiceRecordView>> serviceRecords(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                                     @RequestParam(required = false) String status,
                                                                     @RequestParam(defaultValue = "1") int page,
                                                                     @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(attendanceService.listServiceRecords(CurrentUser.id(), from, to, status, page, size));
    }

    @GetMapping("/me/minutes/summary")
    public ApiResponse<MinutesSummary> minutesSummary() {
        return ApiResponse.ok(attendanceService.minutesSummary(CurrentUser.id()));
    }

    @GetMapping("/me/attendances/{attendanceId}/ledger")
    public ApiResponse<List<LedgerEntryView>> ledger(@PathVariable long attendanceId) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(attendanceService.ledger(p.userId(), p.hasRole("ADMIN"), attendanceId));
    }

    @PostMapping("/admin/attendances/{attendanceId}/corrections")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CorrectionResult> correct(@PathVariable long attendanceId,
                                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @Valid @RequestBody CorrectionRequest req) {
        if (idempotencyKey == null || idempotencyKey.length() < 8 || idempotencyKey.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少有效的 Idempotency-Key 请求头（8–64 个字符）");
        }
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(attendanceService.correct(p.userId(), p.displayName(), attendanceId, idempotencyKey, req));
    }
}
