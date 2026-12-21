package com.yiqilai.volunteer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yiqilai.volunteer.common.*;
import com.yiqilai.volunteer.config.AppProperties;
import com.yiqilai.volunteer.dto.ActivityDtos.*;
import com.yiqilai.volunteer.entity.*;
import com.yiqilai.volunteer.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ActivityService {
    private final CommunityActivityMapper activityMapper;
    private final RegistrationMapper registrationMapper;
    private final AttendanceRecordMapper attendanceMapper;
    private final VolunteerProfileMapper profileMapper;
    private final SysUserMapper userMapper;
    private final CryptoService crypto;
    private final Clock clock;
    private final ZoneId zone;
    private final AuditService auditService;

    public ActivityService(CommunityActivityMapper activityMapper, RegistrationMapper registrationMapper,
                           AttendanceRecordMapper attendanceMapper, VolunteerProfileMapper profileMapper,
                           SysUserMapper userMapper, CryptoService crypto, Clock clock, ZoneId zone, AuditService auditService) {
        this.activityMapper = activityMapper;
        this.registrationMapper = registrationMapper;
        this.attendanceMapper = attendanceMapper;
        this.profileMapper = profileMapper;
        this.userMapper = userMapper;
        this.crypto = crypto;
        this.clock = clock;
        this.zone = zone;
        this.auditService = auditService;
    }

    // ---------- validation ----------

    static Instant req(OffsetDateTime v) {
        return v == null ? null : v.toInstant();
    }

    /** R-01: window ordering and capacity. */
    public static void validateWindows(Instant regStart, Instant regEnd, Instant start, Instant end,
                                       Instant ciOpen, Instant ciClose, Instant coOpen, Instant coClose, Integer capacity) {
        if (capacity == null || capacity < 1) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "容量需为不小于 1 的整数");
        if (regStart == null || regEnd == null || start == null || end == null || ciOpen == null || ciClose == null
                || coOpen == null || coClose == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "时间窗口不完整");
        }
        if (regStart.isAfter(regEnd)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "报名开始时间需早于或等于报名截止时间");
        if (regEnd.isAfter(start)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "报名截止时间需早于或等于活动开始时间");
        if (!start.isBefore(end)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "活动结束时间需晚于开始时间");
        if (ciOpen.isAfter(start)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "签到开放时间需早于或等于活动开始时间");
        if (ciClose.isBefore(start)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "签到截止时间需晚于或等于活动开始时间");
        if (coOpen.isBefore(ciClose)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "签退开放时间需晚于或等于签到截止时间");
        if (coOpen.isAfter(end)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "签退开放时间需早于或等于活动结束时间");
        if (coClose.isBefore(end)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "签退截止时间需晚于或等于活动结束时间");
    }

    // ---------- commands ----------

    @Transactional
    public ActivityView create(long userId, String displayName, String roles, UpsertRequest req) {
        if (!roles.contains("ADMIN") && !roles.contains("ORGANIZER")) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        validateWindows(req(req.registrationStartAt()), req(req.registrationEndAt()), req(req.startAt()), req(req.endAt()),
                req(req.checkinOpenAt()), req(req.checkinCloseAt()), req(req.checkoutOpenAt()), req(req.checkoutCloseAt()), req.capacity());
        Instant now = Instant.now(clock);
        CommunityActivity a = new CommunityActivity();
        applyFields(a, req);
        a.setActivityNo(Ids.businessNo("A", LocalDate.now(clock.withZone(zone))));
        a.setOrganizerId(userId);
        a.setStatus("DRAFT");
        a.setBookedCount(0);
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        activityMapper.insert(a);
        auditService.success(userId, "ACTIVITY_CREATE", "activity", String.valueOf(a.getId()), null, snapshot(a));
        return toView(a, null, Map.of(userId, displayName));
    }

    @Transactional
    public ActivityView update(long userId, boolean admin, long activityId, UpsertRequest req) {
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!admin && !Objects.equals(a.getOrganizerId(), userId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        Instant now = Instant.now(clock);
        Map<String, Object> before = snapshot(a);
        if ("DRAFT".equals(a.getStatus())) {
            validateWindows(req(req.registrationStartAt()), req(req.registrationEndAt()), req(req.startAt()), req(req.endAt()),
                    req(req.checkinOpenAt()), req(req.checkinCloseAt()), req(req.checkoutOpenAt()), req(req.checkoutCloseAt()), req.capacity());
            applyFields(a, req);
        } else if ("PUBLISHED".equals(a.getStatus())) {
            if (!now.isBefore(a.getRegistrationStartAt())) {
                throw new BusinessException(ErrorCode.ACTIVITY_STATE_CONFLICT, "报名开始后活动信息不可再修改");
            }
            boolean criticalChanged = !Objects.equals(a.getStartAt(), req(req.startAt()))
                    || !Objects.equals(a.getEndAt(), req(req.endAt()))
                    || !Objects.equals(a.getRegistrationStartAt(), req(req.registrationStartAt()))
                    || !Objects.equals(a.getRegistrationEndAt(), req(req.registrationEndAt()))
                    || !Objects.equals(a.getCheckinOpenAt(), req(req.checkinOpenAt()))
                    || !Objects.equals(a.getCheckinCloseAt(), req(req.checkinCloseAt()))
                    || !Objects.equals(a.getCheckoutOpenAt(), req(req.checkoutOpenAt()))
                    || !Objects.equals(a.getCheckoutCloseAt(), req(req.checkoutCloseAt()))
                    || !Objects.equals(a.getCapacity(), req.capacity())
                    || !Objects.equals(a.getServiceDate(), LocalDate.ofInstant(req(req.startAt()), zone));
            if (criticalChanged) {
                throw new BusinessException(ErrorCode.ACTIVITY_STATE_CONFLICT, "已发布活动的服务时间、报名与签到签退窗口、容量不可修改");
            }
            a.setTitle(req.title().trim());
            a.setDescription(req.description());
            a.setCategory(req.category());
            a.setCoverUrl(req.coverUrl());
            a.setLocation(req.location().trim());
        } else {
            throw new BusinessException(ErrorCode.ACTIVITY_STATE_CONFLICT, "当前状态的活动不可编辑");
        }
        a.setUpdatedAt(now);
        activityMapper.updateById(a);
        auditService.success(userId, "ACTIVITY_UPDATE", "activity", String.valueOf(activityId), before, snapshot(a));
        return toView(a, null, Map.of(a.getOrganizerId(), displayName(a.getOrganizerId())));
    }

    @Transactional
    public ActivityView publish(long userId, boolean admin, long activityId) {
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!admin && !Objects.equals(a.getOrganizerId(), userId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if ("PUBLISHED".equals(a.getStatus())) {
            return toView(a, null, Map.of(a.getOrganizerId(), displayName(a.getOrganizerId())));
        }
        if (!"DRAFT".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_STATE_CONFLICT);
        validateWindows(a.getRegistrationStartAt(), a.getRegistrationEndAt(), a.getStartAt(), a.getEndAt(),
                a.getCheckinOpenAt(), a.getCheckinCloseAt(), a.getCheckoutOpenAt(), a.getCheckoutCloseAt(), a.getCapacity());
        Instant now = Instant.now(clock);
        if (!a.getEndAt().isAfter(now)) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "活动结束时间已过，请先调整时间");
        int updated = activityMapper.publish(activityId, now);
        if (updated != 1) throw new BusinessException(ErrorCode.ACTIVITY_STATE_CONFLICT);
        a.setStatus("PUBLISHED");
        a.setPublishedAt(now);
        a.setUpdatedAt(now);
        auditService.success(userId, "ACTIVITY_PUBLISH", "activity", String.valueOf(activityId), null, Map.of("status", "PUBLISHED"));
        return toView(a, null, Map.of(a.getOrganizerId(), displayName(a.getOrganizerId())));
    }

    @Transactional
    public ActivityView cancel(long userId, boolean admin, long activityId, String reason) {
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!admin && !Objects.equals(a.getOrganizerId(), userId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if ("CANCELLED".equals(a.getStatus())) {
            return toView(a, null, Map.of(a.getOrganizerId(), displayName(a.getOrganizerId())));
        }
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_STATE_CONFLICT);
        Instant now = Instant.now(clock);
        if (!now.isBefore(a.getCheckinOpenAt())) throw new BusinessException(ErrorCode.ACTIVITY_CANCEL_NOT_ALLOWED);
        if (activityMapper.countAnyAttendance(activityId) > 0) throw new BusinessException(ErrorCode.ACTIVITY_HAS_ATTENDANCE);
        long confirmed = activityMapper.countConfirmed(activityId);
        if (a.getBookedCount() == null || confirmed != a.getBookedCount()) throw new BusinessException(ErrorCode.CONFLICT, "报名人数与名额不一致，请稍后重试");
        String cancelReason = reason == null || reason.isBlank() ? "活动取消" : reason.trim();
        int updated = activityMapper.cancelIfBeforeCheckin(activityId, cancelReason, now);
        if (updated != 1) throw new BusinessException(ErrorCode.ACTIVITY_CANCEL_NOT_ALLOWED);
        int cancelled = registrationMapper.cancelAllConfirmedByActivity(activityId, cancelReason, now);
        if (cancelled != confirmed) throw new BusinessException(ErrorCode.CONFLICT, "报名状态已变化，请重试");
        a.setStatus("CANCELLED");
        a.setCancelReason(cancelReason);
        a.setCancelledAt(now);
        a.setBookedCount(0);
        auditService.success(userId, "ACTIVITY_CANCEL", "activity", String.valueOf(activityId), Map.of("status", "PUBLISHED"), Map.of("status", "CANCELLED", "reason", cancelReason));
        return toView(a, null, Map.of(a.getOrganizerId(), displayName(a.getOrganizerId())));
    }

    private void applyFields(CommunityActivity a, UpsertRequest req) {
        a.setTitle(req.title().trim());
        a.setDescription(req.description());
        a.setCategory(req.category() == null || req.category().isBlank() ? "其他" : req.category().trim());
        a.setCoverUrl(req.coverUrl());
        a.setLocation(req.location().trim());
        a.setRegistrationStartAt(req(req.registrationStartAt()));
        a.setRegistrationEndAt(req(req.registrationEndAt()));
        a.setStartAt(req(req.startAt()));
        a.setEndAt(req(req.endAt()));
        a.setCheckinOpenAt(req(req.checkinOpenAt()));
        a.setCheckinCloseAt(req(req.checkinCloseAt()));
        a.setCheckoutOpenAt(req(req.checkoutOpenAt()));
        a.setCheckoutCloseAt(req(req.checkoutCloseAt()));
        a.setCapacity(req.capacity());
        a.setServiceDate(LocalDate.ofInstant(req(req.startAt()), zone));
    }

    private Map<String, Object> snapshot(CommunityActivity a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", a.getStatus());
        m.put("title", a.getTitle());
        m.put("capacity", a.getCapacity());
        m.put("startAt", String.valueOf(a.getStartAt()));
        m.put("endAt", String.valueOf(a.getEndAt()));
        return m;
    }

    // ---------- queries ----------

    public String phase(CommunityActivity a, Instant now) {
        return switch (a.getStatus()) {
            case "DRAFT" -> "DRAFT";
            case "CANCELLED" -> "CANCELLED";
            case "FINISHED" -> "FINISHED";
            default -> {
                if (now.isBefore(a.getRegistrationStartAt())) yield "REGISTRATION_NOT_STARTED";
                if (!now.isAfter(a.getRegistrationEndAt())) yield "REGISTRATION_OPEN";
                if (now.isBefore(a.getStartAt())) yield "REGISTRATION_CLOSED";
                if (now.isBefore(a.getEndAt())) yield "IN_PROGRESS";
                yield "SERVICE_ENDED";
            }
        };
    }

    public static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    public PageResult<ActivityView> listPublic(long userId, String keyword, String category, LocalDate from, LocalDate to,
                                               int page, int size, String sort) {
        LambdaQueryWrapper<CommunityActivity> w = new LambdaQueryWrapper<>();
        w.in(CommunityActivity::getStatus, List.of("PUBLISHED", "FINISHED"));
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + escapeLike(keyword.trim()) + "%";
            w.and(q -> q.apply("title LIKE {0} ESCAPE '!'", like).or().apply("location LIKE {0} ESCAPE '!'", like)
                    .or().apply("category LIKE {0} ESCAPE '!'", like));
        }
        if (category != null && !category.isBlank()) w.eq(CommunityActivity::getCategory, category.trim());
        if (from != null) w.ge(CommunityActivity::getServiceDate, from);
        if (to != null) w.le(CommunityActivity::getServiceDate, to);
        switch (sort == null ? "start_asc" : sort) {
            case "start_desc" -> w.orderByDesc(CommunityActivity::getStartAt);
            case "latest" -> w.orderByDesc(CommunityActivity::getCreatedAt);
            default -> w.orderByAsc(CommunityActivity::getStartAt);
        }
        Page<CommunityActivity> p = activityMapper.selectPage(new Page<>(page, size), w);
        return PageResult.of(toViews(p.getRecords(), userId), page, size, p.getTotal());
    }

    public ActivityView detail(long activityId, long userId, boolean privileged) {
        CommunityActivity a = activityMapper.selectById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if ("DRAFT".equals(a.getStatus()) && !(privileged || Objects.equals(a.getOrganizerId(), userId))) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return toView(a, userId, Map.of(a.getOrganizerId(), displayName(a.getOrganizerId())));
    }

    public PageResult<ActivityView> listOrganizer(long userId, boolean admin, String status, String keyword, int page, int size) {
        LambdaQueryWrapper<CommunityActivity> w = new LambdaQueryWrapper<>();
        if (!admin) w.eq(CommunityActivity::getOrganizerId, userId);
        if (status != null && !status.isBlank()) w.eq(CommunityActivity::getStatus, status.trim());
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + escapeLike(keyword.trim()) + "%";
            w.apply("(title LIKE {0} ESCAPE '!' OR activity_no LIKE {0} ESCAPE '!')", like);
        }
        w.orderByDesc(CommunityActivity::getCreatedAt);
        Page<CommunityActivity> p = activityMapper.selectPage(new Page<>(page, size), w);
        return PageResult.of(toViews(p.getRecords(), userId), page, size, p.getTotal());
    }

    public PageResult<RosterItem> roster(long activityId, long actorId, boolean admin, int page, int size) {
        CommunityActivity a = requireManageable(activityId, actorId, admin);
        Page<Registration> p = registrationMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<Registration>().eq(Registration::getActivityId, activityId)
                        .eq(Registration::getStatus, "CONFIRMED").orderByAsc(Registration::getRegisteredAt));
        List<RosterItem> items = new ArrayList<>();
        for (Registration r : p.getRecords()) {
            VolunteerProfile prof = profileMapper.selectById(r.getVolunteerId());
            AttendanceRecord att = attendanceMapper.selectByRegistrationId(r.getId());
            items.add(new RosterItem(String.valueOf(r.getId()), r.getRegistrationNo(), String.valueOf(r.getVolunteerId()),
                    maskedName(prof), CryptoService.maskMobile(prof == null ? null : prof.getMobileLast4()),
                    prof == null ? null : prof.getVolunteerNo(), r.getStatus(), r.getSource(), r.getRegisteredAt(),
                    att == null ? null : att.getStatus(), att == null ? null : att.getCheckInAt(),
                    att == null ? null : att.getCheckOutAt(), att == null ? null : att.getEffectiveMinutes()));
        }
        return PageResult.of(items, page, size, p.getTotal());
    }

    public PageResult<AttendanceAdminItem> attendanceList(long activityId, long actorId, boolean admin, int page, int size) {
        CommunityActivity a = requireManageable(activityId, actorId, admin);
        Page<AttendanceRecord> p = attendanceMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<AttendanceRecord>().eq(AttendanceRecord::getActivityId, activityId)
                        .orderByDesc(AttendanceRecord::getCheckInAt));
        List<AttendanceAdminItem> items = new ArrayList<>();
        for (AttendanceRecord att : p.getRecords()) {
            VolunteerProfile prof = profileMapper.selectById(att.getVolunteerId());
            items.add(new AttendanceAdminItem(String.valueOf(att.getId()), String.valueOf(activityId), a.getTitle(),
                    String.valueOf(att.getRegistrationId()), String.valueOf(att.getVolunteerId()), maskedName(prof),
                    prof == null ? null : prof.getVolunteerNo(), att.getStatus(), att.getCheckInAt(), att.getCheckOutAt(),
                    att.getEffectiveMinutes() == null ? 0 : att.getEffectiveMinutes(), att.getCheckinSource(), att.getCheckoutSource(),
                    att.getExceptionCode(), att.getExceptionNote(), att.getVerifiedBy() == null ? null : String.valueOf(att.getVerifiedBy()),
                    att.getVerifiedAt()));
        }
        return PageResult.of(items, page, size, p.getTotal());
    }

    private CommunityActivity requireManageable(long activityId, long actorId, boolean admin) {
        CommunityActivity a = activityMapper.selectById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!admin && !Objects.equals(a.getOrganizerId(), actorId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        return a;
    }

    public String maskedName(VolunteerProfile prof) {
        if (prof == null || prof.getRealNameEnc() == null) return "志愿者";
        try {
            return CryptoService.maskName(crypto.decrypt(prof.getRealNameEnc(), "profile.realName"));
        } catch (Exception e) {
            return "志愿者";
        }
    }

    private String displayName(Long userId) {
        if (userId == null) return "组织方";
        SysUser u = userMapper.selectById(userId);
        return u == null ? "组织方" : u.getDisplayName();
    }

    private List<ActivityView> toViews(List<CommunityActivity> list, long userId) {
        if (list.isEmpty()) return List.of();
        Map<Long, String> organizers = new HashMap<>();
        for (Long oid : list.stream().map(CommunityActivity::getOrganizerId).collect(Collectors.toSet())) {
            organizers.put(oid, displayName(oid));
        }
        Map<Long, Registration> regByActivity = new HashMap<>();
        Map<Long, AttendanceRecord> attByReg = new HashMap<>();
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile != null) {
            List<Long> ids = list.stream().map(CommunityActivity::getId).toList();
            List<Registration> regs = registrationMapper.selectList(new LambdaQueryWrapper<Registration>()
                    .eq(Registration::getVolunteerId, profile.getId()).in(Registration::getActivityId, ids));
            for (Registration r : regs) regByActivity.put(r.getActivityId(), r);
            if (!regs.isEmpty()) {
                for (AttendanceRecord att : attendanceMapper.selectList(new LambdaQueryWrapper<AttendanceRecord>()
                        .in(AttendanceRecord::getRegistrationId, regs.stream().map(Registration::getId).toList()))) {
                    attByReg.put(att.getRegistrationId(), att);
                }
            }
        }
        List<ActivityView> views = new ArrayList<>();
        for (CommunityActivity a : list) views.add(buildView(a, regByActivity.get(a.getId()), attByReg, organizers));
        return views;
    }

    public ActivityView toView(CommunityActivity a, Long userId, Map<Long, String> organizers) {
        Registration reg = null;
        Map<Long, AttendanceRecord> attByReg = new HashMap<>();
        if (userId != null) {
            VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
            if (profile != null) {
                reg = registrationMapper.selectByActivityAndVolunteer(a.getId(), profile.getId());
                if (reg != null) {
                    AttendanceRecord att = attendanceMapper.selectByRegistrationId(reg.getId());
                    if (att != null) attByReg.put(reg.getId(), att);
                }
            }
        }
        return buildView(a, reg, attByReg, organizers);
    }

    private ActivityView buildView(CommunityActivity a, Registration reg, Map<Long, AttendanceRecord> attByReg, Map<Long, String> organizers) {
        Instant now = Instant.now(clock);
        int booked = a.getBookedCount() == null ? 0 : a.getBookedCount();
        int remaining = Math.max(0, a.getCapacity() - booked);
        MyParticipation mp = null;
        if (reg != null) {
            AttendanceRecord att = attByReg.get(reg.getId());
            mp = new MyParticipation(reg.getStatus() != null, String.valueOf(reg.getId()), reg.getStatus(), att == null ? null : att.getStatus());
        }
        Organization org = new Organization(String.valueOf(a.getOrganizerId()), organizers.getOrDefault(a.getOrganizerId(), "组织方"));
        return new ActivityView(String.valueOf(a.getId()), a.getActivityNo(), a.getTitle(), a.getCoverUrl(), a.getDescription(),
                a.getCategory(), a.getLocation(), a.getServiceDate(), a.getRegistrationStartAt(), a.getRegistrationEndAt(),
                a.getStartAt(), a.getEndAt(), a.getCheckinOpenAt(), a.getCheckinCloseAt(), a.getCheckoutOpenAt(),
                a.getCheckoutCloseAt(), a.getCapacity(), booked, remaining, a.getStatus(), phase(a, now), a.getCancelReason(), org, mp);
    }
}
