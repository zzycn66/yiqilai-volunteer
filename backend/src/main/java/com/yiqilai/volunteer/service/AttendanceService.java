package com.yiqilai.volunteer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yiqilai.volunteer.common.*;
import com.yiqilai.volunteer.dto.AttendanceDtos.*;
import com.yiqilai.volunteer.entity.*;
import com.yiqilai.volunteer.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class AttendanceService {
    private final CommunityActivityMapper activityMapper;
    private final RegistrationMapper registrationMapper;
    private final AttendanceRecordMapper attendanceMapper;
    private final ServiceRecordMapper serviceRecordMapper;
    private final ServiceMinutesLedgerMapper ledgerMapper;
    private final VolunteerProfileMapper profileMapper;
    private final AttendanceCorrectionMapper correctionMapper;
    private final AuthService authService;
    private final AuditService auditService;
    private final Clock clock;

    public AttendanceService(CommunityActivityMapper activityMapper, RegistrationMapper registrationMapper,
                             AttendanceRecordMapper attendanceMapper, ServiceRecordMapper serviceRecordMapper,
                             ServiceMinutesLedgerMapper ledgerMapper, VolunteerProfileMapper profileMapper,
                             AttendanceCorrectionMapper correctionMapper, AuthService authService,
                             AuditService auditService, Clock clock) {
        this.activityMapper = activityMapper;
        this.registrationMapper = registrationMapper;
        this.attendanceMapper = attendanceMapper;
        this.serviceRecordMapper = serviceRecordMapper;
        this.ledgerMapper = ledgerMapper;
        this.profileMapper = profileMapper;
        this.correctionMapper = correctionMapper;
        this.authService = authService;
        this.auditService = auditService;
        this.clock = clock;
    }

    /** Thrown after an exception attendance has been persisted; must be committed (noRollbackFor). */
    public static class AttendanceExceptionRecorded extends BusinessException {
        public AttendanceExceptionRecorded(Object data) {
            super(ErrorCode.ATTENDANCE_EXCEPTION_RECORDED, ErrorCode.ATTENDANCE_EXCEPTION_RECORDED.message(), data);
        }
    }

    // ---------- effective period (R-07) ----------

    public record Effective(Instant start, Instant end, boolean valid, int minutes) {}

    public static Effective effective(Instant checkInAt, Instant checkOutAt, Instant activityStart, Instant activityEnd) {
        Instant s = checkInAt.isAfter(activityStart) ? checkInAt : activityStart;
        Instant e = checkOutAt.isBefore(activityEnd) ? checkOutAt : activityEnd;
        if (!e.isAfter(s)) return new Effective(s, e, false, 0);
        long seconds = Duration.between(s, e).getSeconds();
        int minutes = (int) Math.max(1L, seconds / 60L);
        return new Effective(s, e, true, minutes);
    }

    // ---------- check-in ----------

    public record CheckInResult(AttendanceView attendance, boolean duplicate) {}

    public void precheckCheckIn(long userId, long activityId) {
        CommunityActivity a = activityMapper.selectById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration reg = registrationMapper.selectByActivityAndVolunteer(activityId, profile.getId());
        if (reg == null || !"CONFIRMED".equals(reg.getStatus())) {
            throw new BusinessException(ErrorCode.ATTENDANCE_NOT_FOUND, "未找到这场活动的有效报名，请先报名并通过审核");
        }
        AttendanceRecord existing = attendanceMapper.selectByRegistrationId(reg.getId());
        if (existing != null) return;
        Instant now = Instant.now(clock);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        if (now.isBefore(a.getCheckinOpenAt()) || now.isAfter(a.getCheckinCloseAt())) throw new BusinessException(ErrorCode.CHECKIN_WINDOW_CLOSED);
    }

    @Transactional
    public CheckInResult checkIn(long userId, long activityId, String source) {
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration reg = registrationMapper.lockByActivityAndVolunteer(activityId, profile.getId());
        if (reg == null || !"CONFIRMED".equals(reg.getStatus())) {
            throw new BusinessException(ErrorCode.ATTENDANCE_NOT_FOUND, "未找到这场活动的有效报名，请先报名并通过审核");
        }
        AttendanceRecord existing = attendanceMapper.selectByRegistrationId(reg.getId());
        if (existing != null) return new CheckInResult(toView(existing, a), true);
        Instant now = Instant.now(clock);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        if (now.isBefore(a.getCheckinOpenAt()) || now.isAfter(a.getCheckinCloseAt())) throw new BusinessException(ErrorCode.CHECKIN_WINDOW_CLOSED);
        AttendanceRecord att = new AttendanceRecord();
        att.setRegistrationId(reg.getId());
        att.setActivityId(activityId);
        att.setVolunteerId(profile.getId());
        att.setStatus("CHECKED_IN");
        att.setCheckInAt(now);
        att.setCheckinSource(source);
        att.setEffectiveMinutes(0);
        att.setCreatedAt(now);
        att.setUpdatedAt(now);
        attendanceMapper.insert(att);
        auditService.success(userId, "ATTENDANCE_CHECK_IN", "attendance", String.valueOf(att.getId()), null,
                Map.of("activityId", activityId, "status", "CHECKED_IN", "source", source));
        return new CheckInResult(toView(att, a), false);
    }

    // ---------- check-out ----------

    public void precheckCheckOut(long userId, long activityId) {
        CommunityActivity a = activityMapper.selectById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        AttendanceRecord att = attendanceMapper.selectByActivityAndVolunteer(activityId, profile.getId());
        if (att == null) throw new BusinessException(ErrorCode.ATTENDANCE_NOT_CHECKED_IN);
        if ("COMPLETED".equals(att.getStatus())) return;
        if ("EXCEPTION".equals(att.getStatus())) throw new BusinessException(ErrorCode.ATTENDANCE_EXCEPTION_RECORDED);
        if (!"CHECKED_IN".equals(att.getStatus())) throw new BusinessException(ErrorCode.ATTENDANCE_STATE_CONFLICT);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        Instant now = Instant.now(clock);
        if (now.isBefore(a.getCheckoutOpenAt()) || now.isAfter(a.getCheckoutCloseAt())) throw new BusinessException(ErrorCode.CHECKOUT_WINDOW_CLOSED);
    }

    @Transactional(noRollbackFor = AttendanceExceptionRecorded.class)
    public CheckOutResult checkOut(long userId, long activityId, String source) {
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = authService.requireActiveProfile(userId);
        Registration reg = registrationMapper.lockByActivityAndVolunteer(activityId, profile.getId());
        if (reg == null) throw new BusinessException(ErrorCode.ATTENDANCE_NOT_FOUND);
        AttendanceRecord att = attendanceMapper.selectByActivityAndVolunteer(activityId, profile.getId());
        if (att == null) throw new BusinessException(ErrorCode.ATTENDANCE_NOT_CHECKED_IN);
        if ("COMPLETED".equals(att.getStatus())) return buildExistingResult(att, a, profile, true);
        if ("EXCEPTION".equals(att.getStatus())) throw new AttendanceExceptionRecorded(buildExceptionResult(att, a, profile));
        if ("VOIDED".equals(att.getStatus())) throw new BusinessException(ErrorCode.ATTENDANCE_STATE_CONFLICT, "本次出勤时长已作废，如有疑问请联系管理员");
        if (!"CHECKED_IN".equals(att.getStatus())) throw new BusinessException(ErrorCode.ATTENDANCE_STATE_CONFLICT);
        if (!"PUBLISHED".equals(a.getStatus())) throw new BusinessException(ErrorCode.ACTIVITY_NOT_OPEN);
        Instant now = Instant.now(clock);
        if (now.isBefore(a.getCheckoutOpenAt()) || now.isAfter(a.getCheckoutCloseAt())) {
            throw new BusinessException(ErrorCode.CHECKOUT_WINDOW_CLOSED);
        }
        Effective eff = effective(att.getCheckInAt(), now, a.getStartAt(), a.getEndAt());
        if (!eff.valid()) {
            String note = "签退时间早于或等于有效服务开始时间";
            int updated = attendanceMapper.markInvalidCheckout(att.getId(), now, source, "INVALID_PERIOD", note);
            if (updated != 1) throw new BusinessException(ErrorCode.ATTENDANCE_STATE_CONFLICT);
            att.setStatus("EXCEPTION");
            att.setCheckOutAt(now);
            att.setCheckoutSource(source);
            att.setEffectiveMinutes(0);
            att.setExceptionCode("INVALID_PERIOD");
            att.setExceptionNote(note);
            auditService.success(userId, "ATTENDANCE_EXCEPTION", "attendance", String.valueOf(att.getId()),
                    Map.of("status", "CHECKED_IN"), Map.of("status", "EXCEPTION", "code", "INVALID_PERIOD"));
            throw new AttendanceExceptionRecorded(buildExceptionResult(att, a, profile));
        }
        int minutes = eff.minutes();
        int updated = attendanceMapper.completeCheckout(att.getId(), now, source, minutes);
        if (updated != 1) throw new BusinessException(ErrorCode.ATTENDANCE_STATE_CONFLICT);
        att.setStatus("COMPLETED");
        att.setCheckOutAt(now);
        att.setCheckoutSource(source);
        att.setEffectiveMinutes(minutes);
        ServiceRecord sr = new ServiceRecord();
        sr.setAttendanceId(att.getId());
        sr.setActivityId(a.getId());
        sr.setVolunteerId(profile.getId());
        sr.setActivityTitleSnapshot(a.getTitle());
        sr.setServiceDate(a.getServiceDate());
        sr.setEffectiveMinutes(minutes);
        sr.setStatus("ACTIVE");
        sr.setFirstCompletedAt(now);
        sr.setLastAdjustedAt(now);
        sr.setCreatedAt(now);
        sr.setUpdatedAt(now);
        serviceRecordMapper.insert(sr);
        int changed = profileMapper.addMinutes(profile.getId(), minutes);
        if (changed != 1) throw new IllegalStateException("Failed to add minutes to profile " + profile.getId());
        long newTotal = (profile.getTotalMinutes() == null ? 0 : profile.getTotalMinutes()) + minutes;
        ServiceMinutesLedger entry = new ServiceMinutesLedger();
        entry.setVolunteerId(profile.getId());
        entry.setServiceRecordId(sr.getId());
        entry.setAttendanceId(att.getId());
        entry.setEntryType("EARN");
        entry.setMinutesDelta(minutes);
        entry.setBalanceAfter(newTotal);
        entry.setServiceDate(a.getServiceDate());
        entry.setBizKey("ATTENDANCE_EARN:" + att.getId());
        entry.setOccurredAt(now);
        entry.setCreatedAt(now);
        ledgerMapper.insert(entry);
        auditService.success(userId, "ATTENDANCE_CHECK_OUT", "attendance", String.valueOf(att.getId()),
                null, Map.of("status", "COMPLETED", "effectiveMinutes", minutes, "totalMinutes", newTotal));
        return new CheckOutResult(toView(att, a), toView(sr), toLedgerView(entry), newTotal, false);
    }

    private CheckOutResult buildExistingResult(AttendanceRecord att, CommunityActivity a, VolunteerProfile profile, boolean duplicate) {
        ServiceRecord sr = serviceRecordMapper.selectByAttendanceId(att.getId());
        ServiceMinutesLedger entry = ledgerMapper.selectByBizKey("ATTENDANCE_EARN:" + att.getId());
        return new CheckOutResult(toView(att, a), sr == null ? null : toView(sr), entry == null ? null : toLedgerView(entry),
                profile.getTotalMinutes() == null ? 0 : profile.getTotalMinutes(), duplicate);
    }

    private CheckOutResult buildExceptionResult(AttendanceRecord att, CommunityActivity a, VolunteerProfile profile) {
        ServiceRecord sr = serviceRecordMapper.selectByAttendanceId(att.getId());
        return new CheckOutResult(toView(att, a), sr == null ? null : toView(sr), null,
                profile.getTotalMinutes() == null ? 0 : profile.getTotalMinutes(), false);
    }

    // ---------- views ----------

    public static AttendanceView toView(AttendanceRecord att, CommunityActivity a) {
        Instant s = null, e = null;
        if ("COMPLETED".equals(att.getStatus()) && att.getCheckOutAt() != null && a != null) {
            s = att.getCheckInAt().isAfter(a.getStartAt()) ? att.getCheckInAt() : a.getStartAt();
            e = att.getCheckOutAt().isBefore(a.getEndAt()) ? att.getCheckOutAt() : a.getEndAt();
        }
        return new AttendanceView(String.valueOf(att.getId()), String.valueOf(att.getRegistrationId()), String.valueOf(att.getActivityId()),
                att.getStatus(), att.getCheckInAt(), att.getCheckOutAt(), s, e, att.getEffectiveMinutes() == null ? 0 : att.getEffectiveMinutes(),
                att.getCheckinSource(), att.getCheckoutSource(), att.getExceptionCode(), att.getExceptionNote());
    }

    public static ServiceRecordView toView(ServiceRecord sr) {
        return new ServiceRecordView(String.valueOf(sr.getId()), String.valueOf(sr.getAttendanceId()), String.valueOf(sr.getActivityId()),
                sr.getActivityTitleSnapshot(), sr.getServiceDate(), sr.getEffectiveMinutes() == null ? 0 : sr.getEffectiveMinutes(),
                sr.getStatus(), sr.getFirstCompletedAt(), sr.getLastAdjustedAt());
    }

    public static LedgerEntryView toLedgerView(ServiceMinutesLedger l) {
        if (l == null) return null;
        return new LedgerEntryView(String.valueOf(l.getId()), l.getEntryType(), l.getMinutesDelta() == null ? 0 : l.getMinutesDelta(),
                l.getBalanceAfter() == null ? 0 : l.getBalanceAfter(), l.getServiceRecordId() == null ? null : String.valueOf(l.getServiceRecordId()),
                l.getAttendanceId() == null ? null : String.valueOf(l.getAttendanceId()), l.getServiceDate(), l.getBizKey(), l.getOccurredAt());
    }

    // ---------- admin corrections (R-10) ----------

    @Transactional
    public CorrectionResult correct(long operatorId, String operatorName, long attendanceId, String requestId, CorrectionRequest req) {
        AttendanceCorrection replay = correctionMapper.selectByRequestId(requestId);
        if (replay != null) return replayResult(replay, operatorId, operatorName);
        Instant now = Instant.now(clock);
        AttendanceRecord att = attendanceMapper.lockById(attendanceId);
        if (att == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if ("CHECKED_IN".equals(att.getStatus())) throw new BusinessException(ErrorCode.ATTENDANCE_NOT_FINAL);
        String targetStatus = req.targetStatus();
        if (!"COMPLETED".equals(targetStatus) && !"VOIDED".equals(targetStatus)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "目标状态只能为 COMPLETED 或 VOIDED");
        }
        CommunityActivity a = activityMapper.selectById(att.getActivityId());
        if (a == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        int beforeMinutes = "COMPLETED".equals(att.getStatus()) ? (att.getEffectiveMinutes() == null ? 0 : att.getEffectiveMinutes()) : 0;
        Instant targetCheckIn = req.checkInAt() == null ? null : req.checkInAt().toInstant();
        Instant targetCheckOut = req.checkOutAt() == null ? null : req.checkOutAt().toInstant();
        int targetMinutes = 0;
        if ("COMPLETED".equals(targetStatus)) {
            if (targetCheckIn == null || targetCheckOut == null) {
                throw new BusinessException(ErrorCode.ATTENDANCE_CORRECTION_INVALID, "更正为已完成时需提供实际开始与结束时间");
            }
            if (targetCheckOut.isBefore(targetCheckIn)) {
                throw new BusinessException(ErrorCode.ATTENDANCE_CORRECTION_INVALID, "实际结束时间不能早于实际开始时间");
            }
            Effective eff = effective(targetCheckIn, targetCheckOut, a.getStartAt(), a.getEndAt());
            if (!eff.valid()) throw new BusinessException(ErrorCode.ATTENDANCE_CORRECTION_INVALID);
            targetMinutes = eff.minutes();
        }
        boolean sameState = Objects.equals(att.getStatus(), targetStatus)
                && ("VOIDED".equals(targetStatus) || (Objects.equals(att.getCheckInAt(), targetCheckIn) && Objects.equals(att.getCheckOutAt(), targetCheckOut)));
        if (sameState) {
            StatusMinutes before = new StatusMinutes(att.getStatus(), beforeMinutes);
            return new CorrectionResult(null, String.valueOf(attendanceId), before, before, 0, null,
                    new Operator(String.valueOf(operatorId), operatorName), true);
        }
        if ("COMPLETED".equals(targetStatus) && (targetCheckIn == null || targetCheckOut == null)) {
            throw new BusinessException(ErrorCode.ATTENDANCE_CORRECTION_INVALID, "更正为已完成时需提供实际开始与结束时间");
        }
        int delta = targetMinutes - beforeMinutes;
        VolunteerProfile profile = profileMapper.lockById(att.getVolunteerId());
        if (profile == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        Map<String, Object> beforeSnap = new LinkedHashMap<>();
        beforeSnap.put("status", att.getStatus());
        beforeSnap.put("effectiveMinutes", beforeMinutes);
        beforeSnap.put("checkInAt", att.getCheckInAt());
        beforeSnap.put("checkOutAt", att.getCheckOutAt());
        Map<String, Object> afterSnap = new LinkedHashMap<>();
        afterSnap.put("status", targetStatus);
        afterSnap.put("effectiveMinutes", targetMinutes);
        afterSnap.put("checkInAt", "COMPLETED".equals(targetStatus) ? targetCheckIn : att.getCheckInAt());
        afterSnap.put("checkOutAt", "COMPLETED".equals(targetStatus) ? targetCheckOut : att.getCheckOutAt());

        AttendanceCorrection corr = new AttendanceCorrection();
        corr.setAttendanceId(attendanceId);
        corr.setVolunteerId(att.getVolunteerId());
        corr.setBeforeStatus(att.getStatus());
        corr.setAfterStatus(targetStatus);
        corr.setBeforeMinutes(beforeMinutes);
        corr.setAfterMinutes(targetMinutes);
        corr.setMinutesDelta(delta);
        corr.setReason(req.reason().trim());
        corr.setEvidenceUrl(req.evidenceUrl());
        corr.setBeforeJson(JsonUtil.toJson(beforeSnap));
        corr.setAfterJson(JsonUtil.toJson(afterSnap));
        corr.setOperatorId(operatorId);
        corr.setRequestId(requestId);
        corr.setCreatedAt(now);
        correctionMapper.insert(corr);

        Instant newCheckIn = "COMPLETED".equals(targetStatus) ? targetCheckIn : att.getCheckInAt();
        Instant newCheckOut = "COMPLETED".equals(targetStatus) ? targetCheckOut : att.getCheckOutAt();
        String checkoutSource = att.getCheckoutSource();
        if ("COMPLETED".equals(targetStatus) && !Objects.equals(newCheckOut, att.getCheckOutAt())) {
            checkoutSource = "ADMIN";
        }
        int updated = attendanceMapper.applyCorrection(attendanceId, att.getStatus(), targetStatus, newCheckIn, newCheckOut,
                checkoutSource, targetMinutes, operatorId, now);
        if (updated != 1) throw new BusinessException(ErrorCode.ATTENDANCE_STATE_CONFLICT);

        ServiceRecord sr = serviceRecordMapper.selectByAttendanceId(attendanceId);
        if ("COMPLETED".equals(targetStatus)) {
            if (sr == null) {
                sr = new ServiceRecord();
                sr.setAttendanceId(attendanceId);
                sr.setActivityId(a.getId());
                sr.setVolunteerId(att.getVolunteerId());
                sr.setActivityTitleSnapshot(a.getTitle());
                sr.setServiceDate(a.getServiceDate());
                sr.setEffectiveMinutes(targetMinutes);
                sr.setStatus("ACTIVE");
                sr.setFirstCompletedAt(now);
                sr.setLastAdjustedAt(now);
                sr.setCreatedAt(now);
                sr.setUpdatedAt(now);
                serviceRecordMapper.insert(sr);
            } else {
                serviceRecordMapper.updateProjection(sr.getId(), targetMinutes, "ACTIVE", now);
                sr.setEffectiveMinutes(targetMinutes);
                sr.setStatus("ACTIVE");
                sr.setLastAdjustedAt(now);
            }
        } else if (sr != null) {
            serviceRecordMapper.updateProjection(sr.getId(), 0, "VOIDED", now);
            sr.setEffectiveMinutes(0);
            sr.setStatus("VOIDED");
            sr.setLastAdjustedAt(now);
        }

        ServiceMinutesLedger entry = null;
        long newBalance = profile.getTotalMinutes() == null ? 0 : profile.getTotalMinutes();
        if (delta != 0) {
            int changed = profileMapper.addMinutes(profile.getId(), delta);
            if (changed != 1) throw new BusinessException(ErrorCode.ATTENDANCE_CORRECTION_INVALID, "更正后志愿者累计时长将为负数，请先核对记录");
            newBalance = newBalance + delta;
            entry = new ServiceMinutesLedger();
            entry.setVolunteerId(att.getVolunteerId());
            entry.setServiceRecordId(sr == null ? null : sr.getId());
            entry.setAttendanceId(attendanceId);
            entry.setCorrectionId(corr.getId());
            entry.setEntryType("VOIDED".equals(targetStatus) ? "REVERSE" : "ADJUST");
            entry.setMinutesDelta(delta);
            entry.setBalanceAfter(newBalance);
            entry.setServiceDate(a.getServiceDate());
            entry.setBizKey("ATTENDANCE_CORR:" + corr.getId());
            entry.setOccurredAt(now);
            entry.setCreatedBy(operatorId);
            entry.setCreatedAt(now);
            ledgerMapper.insert(entry);
        }
        auditService.success(operatorId, "ATTENDANCE_CORRECTION", "attendance", String.valueOf(attendanceId),
                beforeSnap, Map.of("after", afterSnap, "delta", delta, "correctionId", corr.getId(), "reason", corr.getReason()));
        return new CorrectionResult(String.valueOf(corr.getId()), String.valueOf(attendanceId),
                new StatusMinutes(att.getStatus(), beforeMinutes), new StatusMinutes(targetStatus, targetMinutes),
                delta, entry == null ? null : toLedgerView(entry), new Operator(String.valueOf(operatorId), operatorName), false);
    }

    private CorrectionResult replayResult(AttendanceCorrection c, long operatorId, String operatorName) {
        ServiceMinutesLedger entry = ledgerMapper.selectByBizKey("ATTENDANCE_CORR:" + c.getId());
        return new CorrectionResult(String.valueOf(c.getId()), String.valueOf(c.getAttendanceId()),
                new StatusMinutes(c.getBeforeStatus(), c.getBeforeMinutes() == null ? 0 : c.getBeforeMinutes()),
                new StatusMinutes(c.getAfterStatus(), c.getAfterMinutes() == null ? 0 : c.getAfterMinutes()),
                c.getMinutesDelta() == null ? 0 : c.getMinutesDelta(), entry == null ? null : toLedgerView(entry),
                new Operator(String.valueOf(operatorId), operatorName), false);
    }

    // ---------- queries ----------

    public List<LedgerEntryView> ledger(long actorId, boolean admin, long attendanceId) {
        AttendanceRecord att = attendanceMapper.selectById(attendanceId);
        if (att == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!admin) {
            VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, actorId));
            if (profile == null || !Objects.equals(profile.getId(), att.getVolunteerId())) {
                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
            }
        }
        return ledgerMapper.listByAttendanceId(attendanceId).stream().map(AttendanceService::toLedgerView).toList();
    }

    public PageResult<ServiceRecordView> listServiceRecords(long userId, LocalDate from, LocalDate to, String status, int page, int size) {
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null) return PageResult.of(List.of(), page, size, 0);
        LambdaQueryWrapper<ServiceRecord> w = new LambdaQueryWrapper<ServiceRecord>().eq(ServiceRecord::getVolunteerId, profile.getId());
        if (from != null) w.ge(ServiceRecord::getServiceDate, from);
        if (to != null) w.le(ServiceRecord::getServiceDate, to);
        if (status != null && !status.isBlank()) w.eq(ServiceRecord::getStatus, status.trim());
        w.orderByDesc(ServiceRecord::getServiceDate).orderByDesc(ServiceRecord::getId);
        Page<ServiceRecord> p = serviceRecordMapper.selectPage(new Page<>(page, size), w);
        return PageResult.of(p.getRecords().stream().map(AttendanceService::toView).toList(), page, size, p.getTotal());
    }

    public MinutesSummary minutesSummary(long userId) {
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        long total = ledgerMapper.sumByVolunteer(profile.getId());
        List<ActivityMinutes> byActivity = new ArrayList<>();
        for (Map<String, Object> row : ledgerMapper.byActivity(profile.getId())) {
            long minutes = ((Number) row.getOrDefault("minutes", 0)).longValue();
            byActivity.add(new ActivityMinutes(String.valueOf(row.get("activityId")), String.valueOf(row.get("title")), minutes));
        }
        List<MonthMinutes> byMonth = new ArrayList<>();
        for (Map<String, Object> row : ledgerMapper.monthly(profile.getId())) {
            byMonth.add(new MonthMinutes(String.valueOf(row.get("month")), ((Number) row.getOrDefault("minutes", 0)).longValue()));
        }
        return new MinutesSummary(total, total / 60, total % 60, byActivity, byMonth);
    }

    // ---------- scheduled: finish expired activities (R-09) ----------

    @Transactional
    public void finishExpiredActivity(long activityId) {
        Instant now = Instant.now(clock);
        CommunityActivity a = activityMapper.lockById(activityId);
        if (a == null || !"PUBLISHED".equals(a.getStatus()) || !a.getCheckoutCloseAt().isBefore(now)) return;
        int updated = activityMapper.finishIfExpired(activityId, now);
        if (updated != 1) return;
        int affected = attendanceMapper.markMissingCheckout(activityId, "NO_CHECK_OUT", "活动签退窗口已结束，未签退");
        auditService.success(null, "ACTIVITY_FINISH", "activity", String.valueOf(activityId),
                Map.of("status", "PUBLISHED"), Map.of("status", "FINISHED", "exceptionAttendance", affected));
    }
}
