package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.dto.ActivityDtos.*;
import com.yiqilai.volunteer.security.AuthPrincipal;
import com.yiqilai.volunteer.security.CurrentUser;
import com.yiqilai.volunteer.service.ActivityService;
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
public class ActivityController {
    private final ActivityService activityService;

    public ActivityController(ActivityService activityService) {
        this.activityService = activityService;
    }

    @GetMapping("/activities")
    public ApiResponse<PageResult<ActivityView>> list(@RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String category,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size,
                                                      @RequestParam(required = false) String sort) {
        return ApiResponse.ok(activityService.listPublic(CurrentUser.id(), keyword, category, from, to, page, size, sort));
    }

    @GetMapping("/activities/{activityId}")
    public ApiResponse<ActivityView> detail(@PathVariable long activityId) {
        return ApiResponse.ok(activityService.detail(activityId, CurrentUser.id(), CurrentUser.isAdmin()));
    }

    @GetMapping("/organizer/activities")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ApiResponse<PageResult<ActivityView>> organizerList(@RequestParam(required = false) String status,
                                                               @RequestParam(required = false) String keyword,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(activityService.listOrganizer(p.userId(), p.hasRole("ADMIN"), status, keyword, page, size));
    }

    @PostMapping("/activities")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ResponseEntity<ApiResponse<ActivityView>> create(@Valid @RequestBody UpsertRequest req) {
        AuthPrincipal p = CurrentUser.get();
        ActivityView view = activityService.create(p.userId(), p.displayName(), String.join(",", p.roles()), req);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(view));
    }

    @PatchMapping("/activities/{activityId}")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ApiResponse<ActivityView> update(@PathVariable long activityId, @Valid @RequestBody UpsertRequest req) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(activityService.update(p.userId(), p.hasRole("ADMIN"), activityId, req));
    }

    @PostMapping("/activities/{activityId}/publish")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ApiResponse<ActivityView> publish(@PathVariable long activityId) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(activityService.publish(p.userId(), p.hasRole("ADMIN"), activityId));
    }

    @PostMapping("/activities/{activityId}/cancel")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ApiResponse<ActivityView> cancel(@PathVariable long activityId, @RequestBody(required = false) CancelRequest req) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(activityService.cancel(p.userId(), p.hasRole("ADMIN"), activityId, req == null ? null : req.reason()));
    }

    @GetMapping("/activities/{activityId}/roster")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ApiResponse<PageResult<RosterItem>> roster(@PathVariable long activityId,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(activityService.roster(activityId, p.userId(), p.hasRole("ADMIN"), page, size));
    }

    @GetMapping("/activities/{activityId}/attendance")
    @PreAuthorize("hasAnyRole('ORGANIZER','ADMIN')")
    public ApiResponse<PageResult<AttendanceAdminItem>> attendance(@PathVariable long activityId,
                                                                   @RequestParam(defaultValue = "1") int page,
                                                                   @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = CurrentUser.get();
        return ApiResponse.ok(activityService.attendanceList(activityId, p.userId(), p.hasRole("ADMIN"), page, size));
    }
}
