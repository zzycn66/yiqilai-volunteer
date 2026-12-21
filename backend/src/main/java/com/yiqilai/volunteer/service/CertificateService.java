package com.yiqilai.volunteer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yiqilai.volunteer.common.*;
import com.yiqilai.volunteer.config.AppProperties;
import com.yiqilai.volunteer.dto.CertificateDtos;
import com.yiqilai.volunteer.entity.*;
import com.yiqilai.volunteer.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class CertificateService {
    public static final String FORMAT_VERSION = "1";

    private final CertificateApplicationMapper certificateMapper;
    private final VolunteerProfileMapper profileMapper;
    private final ServiceMinutesLedgerMapper ledgerMapper;
    private final ServiceRecordMapper serviceRecordMapper;
    private final AuditService auditService;
    private final CryptoService crypto;
    private final AppProperties props;
    private final Clock clock;
    private final ZoneId zone;

    public CertificateService(CertificateApplicationMapper certificateMapper, VolunteerProfileMapper profileMapper,
                              ServiceMinutesLedgerMapper ledgerMapper, ServiceRecordMapper serviceRecordMapper,
                              AuditService auditService, CryptoService crypto, AppProperties props, Clock clock, ZoneId zone) {
        this.certificateMapper = certificateMapper;
        this.profileMapper = profileMapper;
        this.ledgerMapper = ledgerMapper;
        this.serviceRecordMapper = serviceRecordMapper;
        this.auditService = auditService;
        this.crypto = crypto;
        this.props = props;
        this.clock = clock;
        this.zone = zone;
    }

    public static class CertificateStaleException extends BusinessException {
        public CertificateStaleException() {
            super(ErrorCode.CERT_SNAPSHOT_STALE);
        }
    }

    // ---------- read-only candidates for AI preparation ----------

    public record Candidate(LocalDate periodStart, LocalDate periodEnd, int totalMinutes, int serviceCount) {}

    public Candidate precheckApply(long userId, LocalDate periodStart, LocalDate periodEnd, String purpose) {
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        if (!"ACTIVE".equals(profile.getStatus())) throw new BusinessException(ErrorCode.PROFILE_NOT_ACTIVE);
        validatePeriod(periodStart, periodEnd);
        if (purpose == null || purpose.isBlank() || purpose.trim().length() > 255) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "证明用途需为 1–255 个字符");
        }
        if (certificateMapper.selectPending(profile.getId()) != null) throw new BusinessException(ErrorCode.CERT_PENDING_EXISTS);
        List<ServiceMinutesLedger> rows = ledgerMapper.listForPeriod(profile.getId(), periodStart, periodEnd);
        long total = rows.stream().mapToLong(r -> r.getMinutesDelta() == null ? 0 : r.getMinutesDelta()).sum();
        if (total <= 0) throw new BusinessException(ErrorCode.CERT_PERIOD_EMPTY);
        int count = (int) rows.stream().map(ServiceMinutesLedger::getServiceRecordId).filter(Objects::nonNull).distinct().count();
        return new Candidate(periodStart, periodEnd, (int) total, count);
    }

    private void validatePeriod(LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart == null || periodEnd == null) throw new BusinessException(ErrorCode.CERT_INVALID_PERIOD);
        if (periodStart.isAfter(periodEnd)) throw new BusinessException(ErrorCode.CERT_INVALID_PERIOD, "证明期间开始日期需早于或等于结束日期");
        long days = ChronoUnit.DAYS.between(periodStart, periodEnd) + 1;
        if (days > props.getCertificate().getMaxPeriodDays()) {
            throw new BusinessException(ErrorCode.CERT_INVALID_PERIOD, "证明期间最长 " + props.getCertificate().getMaxPeriodDays() + " 天，请缩短后重新选择");
        }
        if (periodEnd.isAfter(LocalDate.now(clock.withZone(zone)))) {
            throw new BusinessException(ErrorCode.CERT_INVALID_PERIOD, "证明期间结束日期不能晚于今天");
        }
    }

    // ---------- apply (R-11) ----------

    @Transactional
    public CertificateApplication apply(long userId, LocalDate periodStart, LocalDate periodEnd, String purpose, String idempotencyKey) {
        VolunteerProfile profile = profileMapper.lockByUserId(userId);
        if (profile == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        if (!"ACTIVE".equals(profile.getStatus())) throw new BusinessException(ErrorCode.PROFILE_NOT_ACTIVE);
        validatePeriod(periodStart, periodEnd);
        if (purpose == null || purpose.isBlank() || purpose.trim().length() > 255) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "证明用途需为 1–255 个字符");
        }
        String use = purpose.trim();
        CertificateApplication replay = certificateMapper.selectByIdempotency(profile.getId(), idempotencyKey);
        if (replay != null) return replay;
        if (certificateMapper.selectPending(profile.getId()) != null) {
            CertificateApplication existing = certificateMapper.selectPending(profile.getId());
            throw new BusinessException(ErrorCode.CERT_PENDING_EXISTS, ErrorCode.CERT_PENDING_EXISTS.message(),
                    existing == null ? null : Map.of("existingId", String.valueOf(existing.getId())));
        }
        List<ServiceMinutesLedger> rows = ledgerMapper.listForPeriod(profile.getId(), periodStart, periodEnd);
        long total = 0;
        for (ServiceMinutesLedger r : rows) total += r.getMinutesDelta() == null ? 0 : r.getMinutesDelta();
        if (total <= 0) throw new BusinessException(ErrorCode.CERT_PERIOD_EMPTY);
        if (total > Integer.MAX_VALUE) throw new BusinessException(ErrorCode.CERT_INVALID_PERIOD, "期间服务时长超出可申请范围，请缩短期间");
        Map<Long, String> titleCache = new HashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        Set<Long> recordIds = new LinkedHashSet<>();
        for (ServiceMinutesLedger r : rows) {
            recordIds.add(r.getServiceRecordId());
            String title = titleCache.computeIfAbsent(r.getServiceRecordId(), rid -> {
                ServiceRecord sr = serviceRecordMapper.selectById(rid);
                return sr == null ? "志愿服务" : sr.getActivityTitleSnapshot();
            });
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ledgerId", String.valueOf(r.getId()));
            item.put("serviceRecordId", String.valueOf(r.getServiceRecordId()));
            item.put("activityTitle", title);
            item.put("serviceDate", r.getServiceDate().toString());
            item.put("entryType", r.getEntryType());
            item.put("minutesDelta", r.getMinutesDelta());
            item.put("occurredAt", r.getOccurredAt().toString());
            items.add(item);
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("version", FORMAT_VERSION);
        snapshot.put("volunteerId", String.valueOf(profile.getId()));
        snapshot.put("periodStart", periodStart.toString());
        snapshot.put("periodEnd", periodEnd.toString());
        snapshot.put("totalMinutes", total);
        snapshot.put("serviceCount", recordIds.size());
        snapshot.put("items", items);
        String canonical = JsonUtil.canonical(snapshot);
        String hash = sha256Hex(canonical);
        Instant now = Instant.now(clock);
        CertificateApplication app = new CertificateApplication();
        app.setApplicationNo(Ids.businessNo("C", LocalDate.now(clock.withZone(zone))));
        app.setVolunteerId(profile.getId());
        app.setPeriodStart(periodStart);
        app.setPeriodEnd(periodEnd);
        app.setPurpose(use);
        app.setTotalMinutes((int) total);
        app.setServiceCount(recordIds.size());
        app.setSnapshotJson(canonical);
        app.setSnapshotHash(hash);
        app.setIdempotencyKey(idempotencyKey);
        app.setStatus("PENDING_REVIEW");
        app.setCreatedAt(now);
        app.setUpdatedAt(now);
        certificateMapper.insert(app);
        auditService.success(userId, "CERTIFICATE_APPLY", "certificate_application", String.valueOf(app.getId()),
                null, Map.of("periodStart", periodStart.toString(), "periodEnd", periodEnd.toString(), "totalMinutes", total, "snapshotHash", hash));
        return app;
    }

    // ---------- withdraw ----------

    @Transactional
    public CertificateApplication withdraw(long userId, long id) {
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        CertificateApplication app = certificateMapper.lockById(id);
        if (app == null || !Objects.equals(app.getVolunteerId(), profile.getId())) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if ("WITHDRAWN".equals(app.getStatus())) return app;
        if (!"PENDING_REVIEW".equals(app.getStatus())) throw new BusinessException(ErrorCode.CERT_NOT_WITHDRAWABLE);
        if (certificateMapper.markWithdrawn(id) != 1) throw new BusinessException(ErrorCode.CERT_NOT_WITHDRAWABLE);
        app.setStatus("WITHDRAWN");
        app.setUpdatedAt(Instant.now(clock));
        auditService.success(userId, "CERTIFICATE_WITHDRAW", "certificate_application", String.valueOf(id),
                Map.of("status", "PENDING_REVIEW"), Map.of("status", "WITHDRAWN"));
        return app;
    }

    // ---------- review ----------

    @Transactional(noRollbackFor = CertificateStaleException.class)
    public CertificateApplication review(long reviewerId, long id, String decision, String comment) {
        CertificateApplication snapshot = certificateMapper.selectById(id);
        if (snapshot == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        profileMapper.lockById(snapshot.getVolunteerId());
        CertificateApplication app = certificateMapper.lockById(id);
        if (app == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!"PENDING_REVIEW".equals(app.getStatus())) throw new BusinessException(ErrorCode.CERT_ALREADY_FINAL);
        String d = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
        if (!"APPROVE".equals(d) && !"REJECT".equals(d)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "审核结果只能为 APPROVE 或 REJECT");
        }
        Instant now = Instant.now(clock);
        String useComment = comment == null ? null : comment.trim();
        if (useComment != null && useComment.length() > 500) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "审核意见最长 500 字");
        if ("REJECT".equals(d)) {
            if (useComment == null || useComment.isEmpty()) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "驳回时必须填写审核意见");
            app.setStatus("REJECTED");
            app.setReviewerId(reviewerId);
            app.setReviewComment(useComment);
            app.setReviewedAt(now);
            app.setUpdatedAt(now);
            certificateMapper.updateById(app);
            auditService.success(reviewerId, "CERTIFICATE_REJECT", "certificate_application", String.valueOf(id),
                    Map.of("status", "PENDING_REVIEW"), Map.of("status", "REJECTED", "comment", useComment));
            return app;
        }
        long recomputed = ledgerMapper.sumByVolunteerPeriod(app.getVolunteerId(), app.getPeriodStart(), app.getPeriodEnd());
        boolean hashOk = snapshotHashValid(app);
        if (!hashOk || recomputed != app.getTotalMinutes()) {
            certificateMapper.markStale(id);
            app.setStatus("STALE");
            app.setUpdatedAt(now);
            auditService.success(reviewerId, "CERTIFICATE_STALE", "certificate_application", String.valueOf(id),
                    Map.of("status", "PENDING_REVIEW"), Map.of("status", "STALE", "recomputedMinutes", recomputed));
            throw new CertificateStaleException();
        }
        app.setStatus("ISSUED");
        app.setVerificationCode(Ids.secureHex(16));
        app.setReviewerId(reviewerId);
        app.setReviewComment(useComment == null || useComment.isEmpty() ? null : useComment);
        app.setReviewedAt(now);
        app.setIssuedAt(now);
        app.setUpdatedAt(now);
        certificateMapper.updateById(app);
        auditService.success(reviewerId, "CERTIFICATE_ISSUE", "certificate_application", String.valueOf(id),
                Map.of("status", "PENDING_REVIEW"), Map.of("status", "ISSUED", "totalMinutes", app.getTotalMinutes()));
        return app;
    }

    private boolean snapshotHashValid(CertificateApplication app) {
        try {
            if (app.getSnapshotJson() == null || app.getSnapshotHash() == null) return false;
            Object parsed = JsonUtil.mapper().readValue(app.getSnapshotJson(), Object.class);
            String canonical = JsonUtil.canonical(parsed);
            String hash = sha256Hex(canonical);
            return MessageDigest.isEqual(hash.getBytes(StandardCharsets.UTF_8), app.getSnapshotHash().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- queries ----------

    public PageResult<CertificateDtos.CertificateView> listMine(long userId, String status, int page, int size) {
        VolunteerProfile profile = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (profile == null) return PageResult.of(List.of(), page, size, 0);
        LambdaQueryWrapper<CertificateApplication> w = new LambdaQueryWrapper<CertificateApplication>().eq(CertificateApplication::getVolunteerId, profile.getId());
        if (status != null && !status.isBlank()) w.eq(CertificateApplication::getStatus, status.trim());
        w.orderByDesc(CertificateApplication::getCreatedAt).orderByDesc(CertificateApplication::getId);
        Page<CertificateApplication> p = certificateMapper.selectPage(new Page<>(page, size), w);
        List<CertificateDtos.CertificateView> items = p.getRecords().stream().map(a -> toView(a, profile, false)).toList();
        return PageResult.of(items, page, size, p.getTotal());
    }

    public CertificateDtos.CertificateView getMine(long userId, long id) {
        CertificateApplication app = certificateMapper.selectById(id);
        if (app == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile profile = profileMapper.selectById(app.getVolunteerId());
        if (profile == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        VolunteerProfile mine = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (mine == null || !Objects.equals(mine.getId(), profile.getId())) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        return toView(app, profile, false);
    }

    public CertificateDtos.CertificateView getForAdmin(long id) {
        CertificateApplication app = certificateMapper.selectById(id);
        if (app == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        return toView(app, profileMapper.selectById(app.getVolunteerId()), true);
    }

    public PageResult<CertificateDtos.CertificateView> adminList(String status, String keyword, Long volunteerId, int page, int size) {
        LambdaQueryWrapper<CertificateApplication> w = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) w.eq(CertificateApplication::getStatus, status.trim());
        if (volunteerId != null) w.eq(CertificateApplication::getVolunteerId, volunteerId);
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + ActivityService.escapeLike(keyword.trim()) + "%";
            w.apply("(application_no LIKE {0} ESCAPE '!' OR purpose LIKE {0} ESCAPE '!')", like);
        }
        w.orderByAsc(CertificateApplication::getCreatedAt).orderByAsc(CertificateApplication::getId);
        Page<CertificateApplication> p = certificateMapper.selectPage(new Page<>(page, size), w);
        List<CertificateDtos.CertificateView> items = new ArrayList<>();
        for (CertificateApplication app : p.getRecords()) {
            items.add(toView(app, profileMapper.selectById(app.getVolunteerId()), true));
        }
        return PageResult.of(items, page, size, p.getTotal());
    }

    public CertificateDtos.VerifyResult verify(String verificationCode) {
        if (verificationCode == null || verificationCode.isBlank()) return new CertificateDtos.VerifyResult(false, null, null, null, null, null, null);
        CertificateApplication app = certificateMapper.selectIssuedByCode(verificationCode.trim());
        if (app == null) return new CertificateDtos.VerifyResult(false, null, null, null, null, null, null);
        VolunteerProfile prof = profileMapper.selectById(app.getVolunteerId());
        String holder = "志愿者";
        if (prof != null && prof.getRealNameEnc() != null) {
            try {
                holder = CryptoService.maskName(crypto.decrypt(prof.getRealNameEnc(), "profile.realName"));
            } catch (Exception ignored) {
                holder = "志愿者";
            }
        }
        return new CertificateDtos.VerifyResult(true, holder, "益起来社区志愿服务组织", app.getPeriodStart(), app.getPeriodEnd(),
                app.getTotalMinutes() == null ? 0L : app.getTotalMinutes().longValue(), app.getIssuedAt());
    }

    private CertificateDtos.CertificateView toView(CertificateApplication app, VolunteerProfile profile, boolean includeSnapshot) {
        String name = null;
        String vno = null;
        if (profile != null) {
            vno = profile.getVolunteerNo();
            try {
                name = profile.getRealNameEnc() == null ? null : CryptoService.maskName(crypto.decrypt(profile.getRealNameEnc(), "profile.realName"));
            } catch (Exception ignored) {
                name = null;
            }
        }
        boolean issued = "ISSUED".equals(app.getStatus());
        return new CertificateDtos.CertificateView(String.valueOf(app.getId()), app.getApplicationNo(),
                String.valueOf(app.getVolunteerId()), name, vno, app.getPeriodStart(), app.getPeriodEnd(), app.getPurpose(),
                app.getTotalMinutes() == null ? 0 : app.getTotalMinutes(), app.getServiceCount() == null ? 0 : app.getServiceCount(),
                app.getStatus(), app.getSnapshotHash(), issued ? app.getVerificationCode() : null,
                issued ? app.getIssuedAt() : null, app.getCreatedAt(), app.getReviewedAt(), app.getReviewComment(),
                includeSnapshot ? app.getSnapshotJson() : null);
    }
}
