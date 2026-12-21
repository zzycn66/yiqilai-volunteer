package com.yiqilai.volunteer.ai;

import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.JsonUtil;
import com.yiqilai.volunteer.dto.AttendanceDtos;
import com.yiqilai.volunteer.entity.*;
import com.yiqilai.volunteer.mapper.AiChatMessageMapper;
import com.yiqilai.volunteer.mapper.AiChatSessionMapper;
import com.yiqilai.volunteer.mapper.AiPendingActionMapper;
import com.yiqilai.volunteer.service.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 确认并执行待确认动作。确认在单个数据库事务内完成：锁 pending 行 → 重新校验并调用领域服务 → 业务写入、审计、
 * pending 置 CONFIRMED 并写 result_json。可预期的业务拒绝（BusinessException，发生在任何写之前）会让 FAILED 状态提交；
 * 未知异常回滚整个事务，动作保持 PENDING。
 */
@Service
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
public class AiPendingConfirmService {
    private static final String SOURCE_AI = "AI";

    public record ConfirmOutcome(String actionKey, String status, String toolName, Object result, Instant executedAt) {}

    private record Outcome(String resourceType, String resourceId, Map<String, Object> result) {}

    @FunctionalInterface
    private interface Executor {
        Outcome execute(long userId, String actionKey, String argsJson) throws BusinessException;
    }

    private final Map<String, Executor> executors;
    private final AiPendingActionMapper pendingMapper;
    private final AiChatSessionMapper sessionMapper;
    private final AiChatMessageMapper messageMapper;
    private final AiPendingActionService pendingActionService;
    private final RegistrationService registrationService;
    private final AttendanceService attendanceService;
    private final CertificateService certificateService;
    private final AuditService auditService;
    private final Clock clock;

    public AiPendingConfirmService(AiPendingActionMapper pendingMapper, AiChatSessionMapper sessionMapper,
                                   AiChatMessageMapper messageMapper, AiPendingActionService pendingActionService,
                                   RegistrationService registrationService, AttendanceService attendanceService,
                                   CertificateService certificateService, AuditService auditService, Clock clock) {
        this.pendingMapper = pendingMapper;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.pendingActionService = pendingActionService;
        this.registrationService = registrationService;
        this.attendanceService = attendanceService;
        this.certificateService = certificateService;
        this.auditService = auditService;
        this.clock = clock;

        Map<String, Executor> m = new LinkedHashMap<>();
        m.put(AiToolName.REGISTER_ACTIVITY.toolName(), this::execRegister);
        m.put(AiToolName.WITHDRAW_REGISTRATION.toolName(), this::execWithdraw);
        m.put(AiToolName.CHECK_IN_ACTIVITY.toolName(), this::execCheckIn);
        m.put(AiToolName.CHECK_OUT_ACTIVITY.toolName(), this::execCheckOut);
        m.put(AiToolName.APPLY_SERVICE_CERTIFICATE.toolName(), this::execApplyCertificate);
        // 启动时校验执行器注册表与工具名枚举一致：任何写工具缺少执行器都拒绝启动。
        for (AiToolName t : AiToolName.values()) {
            if (t.write() && !m.containsKey(t.toolName())) {
                throw new IllegalStateException("Missing AI action executor for tool: " + t.toolName());
            }
        }
        if (m.size() != 5) throw new IllegalStateException("AI action executor registry must contain exactly 5 write tools");
        this.executors = Collections.unmodifiableMap(m);
    }

    public Map<String, Executor> executors() { return executors; }

    @Transactional(noRollbackFor = BusinessException.class)
    public ConfirmOutcome confirm(long userId, String actionKey) {
        Instant started = clock.instant();
        long t0 = System.nanoTime();
        AiPendingAction pa = pendingMapper.lockByActionKey(actionKey);
        if (pa == null || pa.getUserId() == null || pa.getUserId() != userId) {
            throw new BusinessException(ErrorCode.PENDING_ACTION_NOT_FOUND);
        }
        switch (pa.getStatus()) {
            case "CONFIRMED" -> {
                Object result = pa.getResultJson() == null ? null : JsonUtil.fromJson(pa.getResultJson(), Map.class);
                return new ConfirmOutcome(pa.getActionKey(), "CONFIRMED", pa.getToolName(), result,
                        pa.getConfirmedAt() == null ? started : pa.getConfirmedAt());
            }
            case "CANCELLED" -> throw new BusinessException(ErrorCode.PENDING_ACTION_CANCELLED);
            case "EXPIRED" -> throw new BusinessException(ErrorCode.PENDING_ACTION_EXPIRED);
            case "FAILED" -> throw failedException(pa);
            case "PENDING" -> { /* continue */ }
            default -> throw new BusinessException(ErrorCode.PENDING_ACTION_STATE_CONFLICT);
        }
        if (!pa.getExpiresAt().isAfter(started)) {
            pendingMapper.markExpired(pa.getId());
            throw new BusinessException(ErrorCode.PENDING_ACTION_EXPIRED);
        }
        Executor executor = executors.get(pa.getToolName());
        if (executor == null) throw new BusinessException(ErrorCode.PENDING_ACTION_STATE_CONFLICT);

        Outcome outcome;
        try {
            outcome = executor.execute(userId, actionKey, pa.getArgsJson());
            if (outcome == null) throw new IllegalStateException("AI action executor returned no outcome");
        } catch (BusinessException be) {
            // 可预期的业务拒绝：把 FAILED 与错误码提交（noRollbackFor），并按业务错误码返回。
            String code = be.errorCode().name();
            String msg = be.getMessage() == null ? be.errorCode().message() : be.getMessage();
            pendingMapper.markFailed(pa.getId(), code, msg.length() > 500 ? msg.substring(0, 500) : msg);
            auditService.failure(userId, "AI_ACTION_FAILED", pa.getToolName(), String.valueOf(pa.getId()), code);
            logConfirm(pa, "CONFIRM", code, (System.nanoTime() - t0) / 1_000_000L);
            throw be;
        }

        String resultJson = JsonUtil.toJson(outcome.result());
        int changed = pendingMapper.markConfirmed(pa.getId(), started, outcome.resourceType(), outcome.resourceId(), resultJson);
        if (changed != 1) throw new BusinessException(ErrorCode.PENDING_ACTION_STATE_CONFLICT);

        appendConfirmationMessage(pa, outcome, started);
        auditService.success(userId, "AI_ACTION_CONFIRMED", outcome.resourceType(), outcome.resourceId(),
                Map.of("actionKey", actionKey, "tool", pa.getToolName()), outcome.result());
        logConfirm(pa, "CONFIRM", "OK", (System.nanoTime() - t0) / 1_000_000L);
        return new ConfirmOutcome(pa.getActionKey(), "CONFIRMED", pa.getToolName(), outcome.result(), started);
    }

    private void appendConfirmationMessage(AiPendingAction pa, Outcome outcome, Instant now) {
        AiChatSession session = sessionMapper.selectById(pa.getSessionId());
        if (session == null) return;
        AiChatSession locked = sessionMapper.lockByKeyAndUser(session.getSessionKey(), pa.getUserId());
        if (locked == null) return;
        int seq = messageMapper.maxSeqNo(locked.getId()) + 1;
        Object msg = outcome.result().get("message");
        String content = "已确认并执行：" + pa.getSummary() + (msg == null ? "" : "。结果：" + msg);
        if (content.length() > 4000) content = content.substring(0, 4000);
        AiChatMessage m = new AiChatMessage();
        m.setSessionId(locked.getId());
        m.setSeqNo(seq);
        m.setRole("ASSISTANT");
        m.setContent(content);
        m.setPendingActionId(pa.getId());
        m.setCreatedAt(now);
        messageMapper.insert(m);
        sessionMapper.touch(locked.getId(), now);
    }

    private BusinessException failedException(AiPendingAction pa) {
        ErrorCode code;
        try {
            code = ErrorCode.valueOf(pa.getErrorCode() == null ? "INTERNAL_ERROR" : pa.getErrorCode());
        } catch (IllegalArgumentException e) {
            code = ErrorCode.INTERNAL_ERROR;
        }
        String msg = pa.getErrorMessage() == null || pa.getErrorMessage().isBlank() ? code.message() : pa.getErrorMessage();
        return new BusinessException(code, msg);
    }

    private void logConfirm(AiPendingAction pa, String mode, String resultCode, long durationMs) {
        try {
            AiToolInvocation inv = new AiToolInvocation();
            inv.setRequestId("confirm:" + pa.getActionKey());
            inv.setSessionId(pa.getSessionId());
            inv.setUserId(pa.getUserId());
            inv.setToolName(pa.getToolName());
            inv.setToolVersion("v1");
            inv.setMode(mode);
            inv.setArgsRedacted("{}");
            inv.setResultCode(resultCode);
            inv.setResultSummary(resultCode);
            inv.setDurationMs((int) Math.min(Integer.MAX_VALUE, durationMs));
            inv.setPendingActionId(pa.getId());
            inv.setCreatedAt(clock.instant());
            // 通过 mapper 直接插入留痕；调用失败不影响确认事务。
            invocationMapperInsert(inv);
        } catch (RuntimeException ignored) {
            // ignore
        }
    }

    private void invocationMapperInsert(AiToolInvocation inv) {
        this.pendingActionService.recordInvocationDirect(inv);
    }

    private long activityId(String argsJson) {
        AiActionArgs.ActivityAction args;
        try {
            args = JsonUtil.fromJson(argsJson, AiActionArgs.ActivityAction.class);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "待确认动作的参数无法解析");
        }
        if (args == null || args.activityId() == null) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少活动编号");
        try {
            return Long.parseLong(args.activityId().trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "活动编号格式不正确");
        }
    }

    private Outcome execRegister(long userId, String actionKey, String argsJson) {
        long activityId = activityId(argsJson);
        Registration r = registrationService.register(userId, activityId, SOURCE_AI, actionKey);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("registrationId", String.valueOf(r.getId()));
        res.put("registrationNo", r.getRegistrationNo());
        res.put("status", r.getStatus());
        res.put("message", "CONFIRMED".equals(r.getStatus()) ? "报名成功，已占用一个名额。" : "报名状态已更新为 " + r.getStatus() + "。");
        return new Outcome("registration", String.valueOf(r.getId()), res);
    }

    private Outcome execWithdraw(long userId, String actionKey, String argsJson) {
        long activityId = activityId(argsJson);
        Registration r = registrationService.cancelByActivity(userId, activityId, "通过 AI 助手取消报名");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("registrationId", String.valueOf(r.getId()));
        res.put("status", r.getStatus());
        res.put("message", "报名已取消，名额已释放。本次活动不可再次报名。");
        return new Outcome("registration", String.valueOf(r.getId()), res);
    }

    private Outcome execCheckIn(long userId, String actionKey, String argsJson) {
        long activityId = activityId(argsJson);
        AttendanceService.CheckInResult cr = attendanceService.checkIn(userId, activityId, SOURCE_AI);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("attendanceId", cr.attendance().id());
        res.put("status", cr.attendance().status());
        res.put("checkInAt", cr.attendance().checkInAt());
        res.put("message", cr.duplicate() ? "你已完成签到，无需重复签到。" : "签到成功，已记录签到时间。有效时长将在签退后核算。");
        return new Outcome("attendance", cr.attendance().id(), res);
    }

    private Outcome execCheckOut(long userId, String actionKey, String argsJson) {
        long activityId = activityId(argsJson);
        AttendanceDtos.CheckOutResult cr = attendanceService.checkOut(userId, activityId, SOURCE_AI);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("attendanceId", cr.attendance().id());
        res.put("status", cr.attendance().status());
        res.put("effectiveMinutes", cr.attendance().effectiveMinutes());
        res.put("totalMinutes", cr.totalMinutes());
        res.put("message", cr.duplicate() ? "你已完成签退，这是既有的核算结果。" : "签退成功，本次有效服务时长已计入账本。");
        return new Outcome("attendance", cr.attendance().id(), res);
    }

    private Outcome execApplyCertificate(long userId, String actionKey, String argsJson) {
        AiActionArgs.CertificateAction args;
        try {
            args = JsonUtil.fromJson(argsJson, AiActionArgs.CertificateAction.class);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "待确认动作的参数无法解析");
        }
        if (args == null || args.periodStart() == null || args.periodEnd() == null || args.purpose() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "证明申请参数不完整");
        }
        LocalDate start;
        LocalDate end;
        try {
            start = LocalDate.parse(args.periodStart());
            end = LocalDate.parse(args.periodEnd());
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.CERT_INVALID_PERIOD);
        }
        CertificateApplication app = certificateService.apply(userId, start, end, args.purpose(), actionKey);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("applicationId", String.valueOf(app.getId()));
        res.put("applicationNo", app.getApplicationNo());
        res.put("status", app.getStatus());
        res.put("totalMinutes", app.getTotalMinutes());
        res.put("message", "申请已提交，等待管理员审核。审核通过后才会签发证明。");
        return new Outcome("certificate_application", String.valueOf(app.getId()), res);
    }
}
