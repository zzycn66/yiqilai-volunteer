package com.yiqilai.volunteer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yiqilai.volunteer.common.*;
import com.yiqilai.volunteer.dto.AttendanceDtos.AppointmentItem;
import com.yiqilai.volunteer.entity.*;
import com.yiqilai.volunteer.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class RegistrationService {
    private final CommunityActivityMapper activityMapper;
    private final RegistrationMapper registrationMapper;
    private final AttendanceRecordMapper attendanceMapper;
    private final VolunteerProfileMapper profileMapper;
    private final AuthService authService;
    private final ActivityService activityService;
    private final AuditService auditService;
    private final Clock clock;
    private final ZoneId zone;

    public RegistrationService(CommunityActivityMapper activityMapper, RegistrationMapper registrationMapper,
                               AttendanceRecordMapper attendanceMapper, VolunteerProfileMapper profileMapper,
                               AuthService authService, ActivityService activityService, AuditService auditService,
                               Clock clock, ZoneId zone) {
        this.activityMapper = activityMapper;
        this.registrationMapper = registrationMapper;
        this.attendanceMapper = attendanceMapper;
        this.profileMapper = profileMapper;
        this.authService = authService;
        this.activityService = activityService;
        this.auditService = auditService;
        this.clock = clock;
        this.zone = zone;
    }

    /** Read-only eligibility check shared by the web precheck and the AI tool preparation. */
    public void precheckRegister(long userId, long activityId) {
        CommunityActivity a = activityMapper.selectById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration existing = registrationMapper.selectByActivityAndVolunteer(activityId, profile.getId());
        if (existing != null) {
            switch (existing.getStatus()) {
                case "CONFIRMED" -> { return; }
                case "CANCELLED" -> throw new BusinessException(ErrorCode.REG_ALREADY_CANCELLED);
                default -> throw new BusinessException(ErrorCode.REG_ACTIVITY_CANCELLED);
            }
        }
        Instant now = Instant.now(clock);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        if (now.isBefore(a.getRegistrationStartAt()) || now.isAfter(a.getRegistrationEndAt())) throw new BusinessException(ErrorCode.REG_WINDOW_CLOSED);
        if (a.getBookedCount() >= a.getCapacity()) throw new BusinessException(ErrorCode.REG_CAPACITY_FULL);
    }

    @Transactional
    public Registration register(long userId, long activityId, String source, String idempotencyKey) {
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration byKey = registrationMapper.selectOne(new LambdaQueryWrapper<Registration>()
                .eq(Registration::getVolunteerId, profile.getId()).eq(Registration::getIdempotencyKey, idempotencyKey));
        if (byKey != null) {
            if (!Objects.equals(byKey.getActivityId(), activityId)) {
                throw new BusinessException(ErrorCode.VALIDATION_CONFLICT, "幂等键已用于其他活动");
            }
            if ("CONFIRMED".equals(byKey.getStatus())) return byKey;
            if ("CANCELLED".equals(byKey.getStatus())) throw new BusinessException(ErrorCode.REG_ALREADY_CANCELLED);
            throw new BusinessException(ErrorCode.REG_ACTIVITY_CANCELLED);
        }
        Registration existing = registrationMapper.lockByActivityAndVolunteer(activityId, profile.getId());
        if (existing != null) {
            switch (existing.getStatus()) {
                case "CONFIRMED" -> { return existing; }
                case "CANCELLED" -> throw new BusinessException(ErrorCode.REG_ALREADY_CANCELLED);
                default -> throw new BusinessException(ErrorCode.REG_ACTIVITY_CANCELLED);
            }
        }
        Instant now = Instant.now(clock);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        if (now.isBefore(a.getRegistrationStartAt()) || now.isAfter(a.getRegistrationEndAt())) throw new BusinessException(ErrorCode.REG_WINDOW_CLOSED);
        if (a.getBookedCount() >= a.getCapacity()) throw new BusinessException(ErrorCode.REG_CAPACITY_FULL);
        int reserved = activityMapper.reserveOneSeat(activityId, now);
        if (reserved != 1) throw new BusinessException(ErrorCode.REG_CAPACITY_FULL);
        Registration r = new Registration();
        r.setRegistrationNo(Ids.businessNo("R", LocalDate.now(clock.withZone(zone))));
        r.setActivityId(activityId);
        r.setVolunteerId(profile.getId());
        r.setStatus("CONFIRMED");
        r.setSource(source);
        r.setIdempotencyKey(idempotencyKey);
        r.setRegisteredAt(now);
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        registrationMapper.insert(r);
        auditService.success(userId, "REGISTRATION_CREATE", "registration", String.valueOf(r.getId()), null,
                Map.of("activityId", activityId, "status", "CONFIRMED", "source", source));
        return r;
    }

    public void precheckCancel(long userId, long activityId) {
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration r = registrationMapper.selectByActivityAndVolunteer(activityId, profile.getId());
        if (r == null) throw new BusinessException(ErrorCode.REG_NOT_FOUND);
        if ("CANCELLED_BY_ACTIVITY".equals(r.getStatus())) throw new BusinessException(ErrorCode.REG_ACTIVITY_CANCELLED);
        if ("CANCELLED".equals(r.getStatus())) throw new BusinessException(ErrorCode.REG_ALREADY_CANCELLED);
        CommunityActivity a = activityMapper.selectById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        if (attendanceMapper.selectByRegistrationId(r.getId()) != null) {
            throw new BusinessException(ErrorCode.REG_CANCEL_NOT_ALLOWED, "已签到的报名不可自助退出。如需帮助请联系活动组织方。");
        }
        Instant now = Instant.now(clock);
        if (now.isAfter(a.getRegistrationEndAt()) || !now.isBefore(a.getStartAt())) {
            throw new BusinessException(ErrorCode.REG_CANCEL_NOT_ALLOWED);
        }
    }

    @Transactional
    public Registration cancelByActivity(long userId, long activityId, String reason) {
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration r = registrationMapper.selectByActivityAndVolunteer(activityId, profile.getId());
        if (r == null) throw new BusinessException(ErrorCode.REG_NOT_FOUND);
        return cancel(userId, r.getId(), reason);
    }

    @Transactional
    public Registration cancel(long userId, long registrationId, String reason) {
        Registration snapshot = registrationMapper.selectById(registrationId);
        if (snapshot == null) throw new BusinessException(ErrorCode.REG_NOT_FOUND);
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null || !Objects.equals(snapshot.getVolunteerId(), profile.getId())) {
            throw new BusinessException(ErrorCode.REG_NOT_FOUND);
        }
        CommunityActivity a = activityMapper.lockById(snapshot.getActivityId());
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        Registration r = registrationMapper.lockByActivityAndVolunteer(a.getId(), profile.getId());
        if (r == null || !r.getId().equals(registrationId)) throw new BusinessException(ErrorCode.REG_NOT_FOUND);
        if ("CANCELLED".equals(r.getStatus())) return r;
        if ("CANCELLED_BY_ACTIVITY".equals(r.getStatus())) throw new BusinessException(ErrorCode.REG_ACTIVITY_CANCELLED);
        if (!"CONFIRMED".equals(r.getStatus())) throw new BusinessException(ErrorCode.REG_CANCEL_NOT_ALLOWED);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        if (attendanceMapper.selectByRegistrationId(r.getId()) != null) {
            throw new BusinessException(ErrorCode.REG_CANCEL_NOT_ALLOWED, "已签到的报名不可自助退出。如需帮助请联系活动组织方。");
        }
        Instant now = Instant.now(clock);
        if (now.isAfter(a.getRegistrationEndAt()) || !now.isBefore(a.getStartAt())) {
            throw new BusinessException(ErrorCode.REG_CANCEL_NOT_ALLOWED);
        }
        String cancelReason = reason == null || reason.isBlank() ? "志愿者本人退出" : reason.trim();
        int updated = registrationMapper.cancelOwn(r.getId(), cancelReason, now);
        if (updated != 1) throw new BusinessException(ErrorCode.CONFLICT);
        activityMapper.releaseOneSeat(a.getId());
        r.setStatus("CANCELLED");
        r.setCancelledAt(now);
        r.setCancelReason(cancelReason);
        auditService.success(userId, "REGISTRATION_CANCEL", "registration", String.valueOf(r.getId()),
                Map.of("status", "CONFIRMED"), Map.of("status", "CANCELLED", "reason", cancelReason));
        return r;
    }

    public PageResult<AppointmentItem> listMine(long userId, String status, Long activityId, LocalDate from, LocalDate to, int page, int size) {
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null) return PageResult.of(List.of(), page, size, 0);
        LambdaQueryWrapper<Registration> w = new LambdaQueryWrapper<Registration>().eq(Registration::getVolunteerId, profile.getId());
        if (status != null && !status.isBlank()) {
            if ("CANCELLED".equals(status)) w.in(Registration::getStatus, List.of("CANCELLED", "CANCELLED_BY_ACTIVITY"));
            else w.eq(Registration::getStatus, status.trim());
        }
        if (activityId != null) w.eq(Registration::getActivityId, activityId);
        w.orderByDesc(Registration::getRegisteredAt).orderByDesc(Registration::getId);
        Page<Registration> p = registrationMapper.selectPage(new Page<>(page, size), w);
        Instant now = Instant.now(clock);
        List<AppointmentItem> items = new ArrayList<>();
        for (Registration r : p.getRecords()) {
            CommunityActivity a = activityMapper.selectById(r.getActivityId());
            if (a == null) continue;
            LocalDate serviceDate = a.getServiceDate();
            if (from != null && serviceDate.isBefore(from)) continue;
            if (to != null && serviceDate.isAfter(to)) continue;
            AttendanceRecord att = attendanceMapper.selectByRegistrationId(r.getId());
            boolean cancelAllowed = "CONFIRMED".equals(r.getStatus()) && "PUBLISHED".equals(a.getStatus())
                    && !now.isAfter(a.getRegistrationEndAt()) && now.isBefore(a.getStartAt()) && att == null;
            int remaining = Math.max(0, a.getCapacity() - (a.getBookedCount() == null ? 0 : a.getBookedCount()));
            items.add(new AppointmentItem(String.valueOf(r.getId()), r.getRegistrationNo(), String.valueOf(a.getId()), a.getTitle(),
                    a.getCategory(), a.getLocation(), a.getServiceDate(), a.getStartAt(), a.getEndAt(), a.getRegistrationEndAt(),
                    a.getRegistrationStartAt(), a.getCheckinOpenAt(), a.getCheckinCloseAt(), a.getCheckoutOpenAt(), a.getCheckoutCloseAt(),
                    a.getStatus(), activityService.phase(a, now), r.getStatus(), att == null ? null : att.getStatus(),
                    att == null ? null : String.valueOf(att.getId()), r.getRegisteredAt(), cancelAllowed, remaining));
        }
        return PageResult.of(items, page, size, p.getTotal());
    }
}
