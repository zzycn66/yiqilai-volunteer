package com.yiqilai.volunteer.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yiqilai.volunteer.ai.AiPendingActionService;
import com.yiqilai.volunteer.entity.CommunityActivity;
import com.yiqilai.volunteer.entity.ServiceMinutesLedger;
import com.yiqilai.volunteer.entity.ServiceRecord;
import com.yiqilai.volunteer.entity.VolunteerProfile;
import com.yiqilai.volunteer.mapper.CommunityActivityMapper;
import com.yiqilai.volunteer.mapper.ServiceMinutesLedgerMapper;
import com.yiqilai.volunteer.mapper.ServiceRecordMapper;
import com.yiqilai.volunteer.mapper.VolunteerProfileMapper;
import com.yiqilai.volunteer.service.AttendanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 定时任务：活动到期自动结束（缺签退置 EXCEPTION）、待确认动作过期与清理、每日账本只读对账。
 */
@Component
public class ScheduledJobs {
    private static final Logger log = LoggerFactory.getLogger(ScheduledJobs.class);

    private final CommunityActivityMapper activityMapper;
    private final AttendanceService attendanceService;
    private final ObjectProvider<AiPendingActionService> pendingServices;
    private final VolunteerProfileMapper profileMapper;
    private final ServiceRecordMapper serviceRecordMapper;
    private final ServiceMinutesLedgerMapper ledgerMapper;
    private final Clock clock;

    public ScheduledJobs(CommunityActivityMapper activityMapper, AttendanceService attendanceService,
                         ObjectProvider<AiPendingActionService> pendingServices, VolunteerProfileMapper profileMapper,
                         ServiceRecordMapper serviceRecordMapper, ServiceMinutesLedgerMapper ledgerMapper, Clock clock) {
        this.activityMapper = activityMapper;
        this.attendanceService = attendanceService;
        this.pendingServices = pendingServices;
        this.profileMapper = profileMapper;
        this.serviceRecordMapper = serviceRecordMapper;
        this.ledgerMapper = ledgerMapper;
        this.clock = clock;
    }

    /** 每分钟：把已过签退截止时间且仍为 PUBLISHED 的活动结束；仍 CHECKED_IN 的出勤置 EXCEPTION（不发时长）。 */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 20_000L)
    public void finishExpiredActivities() {
        Instant now = clock.instant();
        List<CommunityActivity> candidates = activityMapper.selectList(new LambdaQueryWrapper<CommunityActivity>()
                .eq(CommunityActivity::getStatus, "PUBLISHED")
                .lt(CommunityActivity::getCheckoutCloseAt, now)
                .orderByAsc(CommunityActivity::getCheckoutCloseAt)
                .last("LIMIT 200"));
        for (CommunityActivity a : candidates) {
            try {
                attendanceService.finishExpiredActivity(a.getId());
            } catch (Exception e) {
                log.warn("Activity finish job failed for activityId={}: {}", a.getId(), e.getClass().getSimpleName());
            }
        }
    }

    /** 每 5 分钟：待确认动作到期标记 EXPIRED，并清理 30 天前已终结的记录。 */
    @Scheduled(fixedDelay = 300_000L, initialDelay = 30_000L)
    public void expirePendingActions() {
        AiPendingActionService svc = pendingServices.getIfAvailable();
        if (svc == null) return;
        try {
            svc.expireDue();
            svc.cleanupTerminal();
        } catch (Exception e) {
            log.warn("Pending action expiry job failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 每日 02:30（北京时间）只读对账：档案累计时长、服务记录有效时长必须等于账本流水之和；不一致只告警不修改。 */
    @Scheduled(cron = "0 30 2 * * *", zone = "Asia/Shanghai")
    public void reconcileLedger() {
        List<VolunteerProfile> profiles = profileMapper.selectList(null);
        List<ServiceRecord> records = serviceRecordMapper.selectList(null);
        List<ServiceMinutesLedger> ledgers = ledgerMapper.selectList(null);
        Map<Long, Long> byVolunteer = new HashMap<>();
        Map<Long, Long> byRecord = new HashMap<>();
        for (ServiceMinutesLedger l : ledgers) {
            if (l.getVolunteerId() != null) byVolunteer.merge(l.getVolunteerId(), l.getMinutesDelta() == null ? 0L : l.getMinutesDelta(), Long::sum);
            if (l.getServiceRecordId() != null) byRecord.merge(l.getServiceRecordId(), l.getMinutesDelta() == null ? 0L : l.getMinutesDelta(), Long::sum);
        }
        int mismatches = 0;
        for (VolunteerProfile p : profiles) {
            long expected = byVolunteer.getOrDefault(p.getId(), 0L);
            long recorded = p.getTotalMinutes() == null ? 0L : p.getTotalMinutes();
            if (expected != recorded) {
                mismatches++;
                log.error("Ledger reconciliation mismatch: volunteerProfileId={} recordedTotalMinutes={} ledgerSum={}", p.getId(), recorded, expected);
            }
        }
        for (ServiceRecord r : records) {
            long expected = byRecord.getOrDefault(r.getId(), 0L);
            long recorded = r.getEffectiveMinutes() == null ? 0L : r.getEffectiveMinutes();
            if (expected != recorded) {
                mismatches++;
                log.error("Ledger reconciliation mismatch: serviceRecordId={} effectiveMinutes={} ledgerSum={}", r.getId(), recorded, expected);
            }
        }
        log.info("Ledger reconciliation finished: profiles={} serviceRecords={} ledgerEntries={} mismatches={}",
                profiles.size(), records.size(), ledgers.size(), mismatches);
    }
}
