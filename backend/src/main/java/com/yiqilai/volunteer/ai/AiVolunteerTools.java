package com.yiqilai.volunteer.ai;

import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.JsonUtil;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.dto.ActivityDtos.ActivityView;
import com.yiqilai.volunteer.dto.AttendanceDtos.MinutesSummary;
import com.yiqilai.volunteer.dto.AttendanceDtos.ServiceRecordView;
import com.yiqilai.volunteer.entity.AiPendingAction;
import com.yiqilai.volunteer.service.ActivityService;
import com.yiqilai.volunteer.service.AttendanceService;
import com.yiqilai.volunteer.service.CertificateService;
import com.yiqilai.volunteer.service.RegistrationService;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 暴露给模型的 7 个工具（也是唯一暴露给模型的工具）。工具实现只信任服务端 ToolContext 中的 bag（含 userId / sessionKey），
 * 模型提供的参数只有业务参数。写工具只准备待确认动作，不直接改业务表。
 */
@Component
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
public class AiVolunteerTools {
    private final ActivityService activityService;
    private final RegistrationService registrationService;
    private final AttendanceService attendanceService;
    private final CertificateService certificateService;
    private final AiPendingActionService pendingActionService;
    private final Clock clock;

    public AiVolunteerTools(ActivityService activityService, RegistrationService registrationService,
                            AttendanceService attendanceService, CertificateService certificateService,
                            AiPendingActionService pendingActionService, Clock clock) {
        this.activityService = activityService;
        this.registrationService = registrationService;
        this.attendanceService = attendanceService;
        this.certificateService = certificateService;
        this.pendingActionService = pendingActionService;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 只读工具

    @Tool(name = "query_activities", description = "实时查询当前已发布的活动（可按关键词、分类、活动开始日期范围筛选），返回北京时间服务器时间、分页信息、每场活动的时间地点、名额与我的报名状态。")
    public String queryActivities(
            @ToolParam(required = false, description = "活动标题或地点关键词") String keyword,
            @ToolParam(required = false, description = "活动分类") String category,
            @ToolParam(required = false, description = "活动开始日期范围起（yyyy-MM-dd，北京时间）") String dateFrom,
            @ToolParam(required = false, description = "活动开始日期范围止（yyyy-MM-dd，北京时间）") String dateTo,
            @ToolParam(required = false, description = "页码，默认 1") Integer page,
            @ToolParam(required = false, description = "每页条数，默认 5，最大 10") Integer size,
            ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(compactMap("keyword", keyword, "category", category, "dateFrom", dateFrom, "dateTo", dateTo, "page", page, "size", size));
        try {
            LocalDate from = parseDateOrNull(dateFrom, "dateFrom");
            LocalDate to = parseDateOrNull(dateTo, "dateTo");
            if (from != null && to != null && from.isAfter(to)) {
                return error("VALIDATION_ERROR", "dateFrom 不能晚于 dateTo");
            }
            int p = page == null || page < 1 ? 1 : page;
            int s = size == null ? 5 : Math.max(1, Math.min(10, size));
            PageResult<ActivityView> pr = activityService.listPublic(bag.userId(), keyword, category, from, to, p, s, null);
            List<Map<String, Object>> items = new ArrayList<>();
            for (ActivityView v : pr.items()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", v.id());
                m.put("title", v.title());
                m.put("category", v.category());
                m.put("location", v.location());
                m.put("serviceDate", v.serviceDate());
                m.put("startAt", v.startAt());
                m.put("endAt", v.endAt());
                m.put("registrationEndAt", v.registrationEndAt());
                m.put("capacity", v.capacity());
                m.put("remaining", v.remaining());
                m.put("phase", v.phase());
                m.put("myRegistrationStatus", v.myParticipation() == null ? null : v.myParticipation().registrationStatus());
                items.add(m);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("serverTime", clock.instant().toString());
            out.put("page", pr.page());
            out.put("size", pr.size());
            out.put("total", pr.total());
            out.put("pages", pr.pages());
            out.put("items", items);
            String json = JsonUtil.toJson(out);
            log(bag, "query_activities", "READ", redacted, t0, "OK", "返回 " + items.size() + " 条活动，共 " + pr.total() + " 条", null);
            return json;
        } catch (BusinessException be) {
            String err = error(be.errorCode().name(), be.getMessage());
            log(bag, "query_activities", "READ", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return err;
        }
    }

    @Tool(name = "query_service_records", description = "实时查询当前志愿者自己的有效服务记录（可按服务日期范围筛选），返回全部累计有效分钟数、所选范围内合计分钟数与分页明细。")
    public String queryServiceRecords(
            @ToolParam(required = false, description = "服务日期范围起（yyyy-MM-dd，含当日）") String fromDate,
            @ToolParam(required = false, description = "服务日期范围止（yyyy-MM-dd，含当日）") String toDate,
            @ToolParam(required = false, description = "页码，默认 1") Integer page,
            @ToolParam(required = false, description = "每页条数，默认 10，最大 20") Integer size,
            ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(compactMap("fromDate", fromDate, "toDate", toDate, "page", page, "size", size));
        try {
            LocalDate from = parseDateOrNull(fromDate, "fromDate");
            LocalDate to = parseDateOrNull(toDate, "toDate");
            if (from != null && to != null && from.isAfter(to)) {
                return error("VALIDATION_ERROR", "fromDate 不能晚于 toDate");
            }
            int p = page == null || page < 1 ? 1 : page;
            int s = size == null ? 10 : Math.max(1, Math.min(20, size));
            PageResult<ServiceRecordView> pr = attendanceService.listServiceRecords(bag.userId(), from, to, "ACTIVE", p, s);
            long totalInRange = 0;
            int scanPage = 1;
            while (scanPage <= 50) {
                PageResult<ServiceRecordView> chunk = attendanceService.listServiceRecords(bag.userId(), from, to, "ACTIVE", scanPage, 100);
                for (ServiceRecordView r : chunk.items()) totalInRange += r.effectiveMinutes();
                if (scanPage >= chunk.pages()) break;
                scanPage++;
            }
            MinutesSummary summary = attendanceService.minutesSummary(bag.userId());
            List<Map<String, Object>> items = new ArrayList<>();
            for (ServiceRecordView r : pr.items()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", r.id());
                m.put("activityTitle", r.activityTitle());
                m.put("serviceDate", r.serviceDate());
                m.put("effectiveMinutes", r.effectiveMinutes());
                m.put("status", r.status());
                items.add(m);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("serverTime", clock.instant().toString());
            out.put("totalMinutesAll", summary.totalMinutes());
            out.put("totalMinutesInRange", totalInRange);
            out.put("page", pr.page());
            out.put("size", pr.size());
            out.put("total", pr.total());
            out.put("pages", pr.pages());
            out.put("items", items);
            String json = JsonUtil.toJson(out);
            log(bag, "query_service_records", "READ", redacted, t0, "OK", "返回 " + items.size() + " 条有效服务记录", null);
            return json;
        } catch (BusinessException be) {
            String err = error(be.errorCode().name(), be.getMessage());
            log(bag, "query_service_records", "READ", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return err;
        }
    }

    // ------------------------------------------------------------------ 写意图（仅准备待确认动作）

    @Tool(name = "register_activity", description = "为当前志愿者准备一项「报名活动」的待确认动作。只生成待确认卡片，不会直接报名；用户点击确认后系统才重新校验并办理。")
    public String registerActivity(@ToolParam(description = "活动 ID，来自 query_activities 返回的 id") String activityId,
                                   ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(Map.of("activityId", String.valueOf(activityId)));
        if (!bag.reserveWriteIntent("register_activity")) return writeIntentAlreadyUsed(bag, "register_activity", redacted, t0);
        try {
            long id = parseActivityId(activityId);
            registrationService.precheckRegister(bag.userId(), id);
            ActivityView detail = activityService.detail(id, bag.userId(), false);
            if (detail.myParticipation() != null && "CONFIRMED".equals(detail.myParticipation().registrationStatus())) {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("status", "ALREADY_REGISTERED");
                info.put("activityId", String.valueOf(id));
                info.put("registrationStatus", "CONFIRMED");
                info.put("message", "你已成功报名「" + detail.title() + "」，无需重复报名。");
                log(bag, "register_activity", "PENDING", redacted, t0, "ALREADY_REGISTERED", "已报名，不创建动作", null);
                return JsonUtil.toJson(info);
            }
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("activityId", String.valueOf(id));
            String summary = "报名参加「" + detail.title() + "」。活动时间 " + detail.startAt() + " 至 " + detail.endAt()
                    + "，地点 " + detail.location() + "。确认后将占用 1 个名额，实际结果以确认时的实时校验为准。";
            return prepareAndReturn(bag, AiToolName.REGISTER_ACTIVITY, args, summary, redacted, t0);
        } catch (BusinessException be) {
            log(bag, "register_activity", "PENDING", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return error(be.errorCode().name(), be.getMessage());
        }
    }

    @Tool(name = "withdraw_registration", description = "为当前志愿者准备一项「取消报名」的待确认动作。只生成待确认卡片，不会直接取消；确认后系统会重新校验并取消报名、释放名额。")
    public String withdrawRegistration(@ToolParam(description = "活动 ID") String activityId, ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(Map.of("activityId", String.valueOf(activityId)));
        if (!bag.reserveWriteIntent("withdraw_registration")) return writeIntentAlreadyUsed(bag, "withdraw_registration", redacted, t0);
        try {
            long id = parseActivityId(activityId);
            registrationService.precheckCancel(bag.userId(), id);
            ActivityView detail = activityService.detail(id, bag.userId(), false);
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("activityId", String.valueOf(id));
            String summary = "取消「" + detail.title() + "」的报名。确认后将释放已占用的名额，且本次活动不可再次报名。";
            return prepareAndReturn(bag, AiToolName.WITHDRAW_REGISTRATION, args, summary, redacted, t0);
        } catch (BusinessException be) {
            log(bag, "withdraw_registration", "PENDING", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return error(be.errorCode().name(), be.getMessage());
        }
    }

    @Tool(name = "check_in_activity", description = "为当前志愿者准备一项「活动签到」的待确认动作。只生成待确认卡片，不会直接签到；确认后系统会重新校验签到窗口并记录签到。")
    public String checkInActivity(@ToolParam(description = "活动 ID") String activityId, ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(Map.of("activityId", String.valueOf(activityId)));
        if (!bag.reserveWriteIntent("check_in_activity")) return writeIntentAlreadyUsed(bag, "check_in_activity", redacted, t0);
        try {
            long id = parseActivityId(activityId);
            attendanceService.precheckCheckIn(bag.userId(), id);
            ActivityView detail = activityService.detail(id, bag.userId(), false);
            String attendanceStatus = detail.myParticipation() == null ? null : detail.myParticipation().attendanceStatus();
            if (attendanceStatus != null) {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("status", "ALREADY_CHECKED_IN");
                info.put("activityId", String.valueOf(id));
                info.put("attendanceStatus", attendanceStatus);
                info.put("message", "你已完成「" + detail.title() + "」的签到，无需重复签到。");
                log(bag, "check_in_activity", "PENDING", redacted, t0, "ALREADY_CHECKED_IN", "已签到，不创建动作", null);
                return JsonUtil.toJson(info);
            }
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("activityId", String.valueOf(id));
            String summary = "为「" + detail.title() + "」办理签到。确认后将记录到场时间；有效服务时长需在签退后核算。";
            return prepareAndReturn(bag, AiToolName.CHECK_IN_ACTIVITY, args, summary, redacted, t0);
        } catch (BusinessException be) {
            log(bag, "check_in_activity", "PENDING", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return error(be.errorCode().name(), be.getMessage());
        }
    }

    @Tool(name = "check_out_activity", description = "为当前志愿者准备一项「活动签退」的待确认动作。只生成待确认卡片，不会直接签退；确认后系统会重新校验签退窗口并按规则核算有效服务时长。")
    public String checkOutActivity(@ToolParam(description = "活动 ID") String activityId, ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(Map.of("activityId", String.valueOf(activityId)));
        if (!bag.reserveWriteIntent("check_out_activity")) return writeIntentAlreadyUsed(bag, "check_out_activity", redacted, t0);
        try {
            long id = parseActivityId(activityId);
            attendanceService.precheckCheckOut(bag.userId(), id);
            ActivityView detail = activityService.detail(id, bag.userId(), false);
            String attendanceStatus = detail.myParticipation() == null ? null : detail.myParticipation().attendanceStatus();
            if ("COMPLETED".equals(attendanceStatus)) {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("status", "ALREADY_CHECKED_OUT");
                info.put("activityId", String.valueOf(id));
                info.put("attendanceStatus", attendanceStatus);
                info.put("message", "你已完成「" + detail.title() + "」的签退，无需重复签退；时长以服务记录为准。");
                log(bag, "check_out_activity", "PENDING", redacted, t0, "ALREADY_CHECKED_OUT", "已签退，不创建动作", null);
                return JsonUtil.toJson(info);
            }
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("activityId", String.valueOf(id));
            String summary = "为「" + detail.title() + "」办理签退。确认后系统将按签到时间与活动时间核算有效服务时长，结果以实际核算为准。";
            return prepareAndReturn(bag, AiToolName.CHECK_OUT_ACTIVITY, args, summary, redacted, t0);
        } catch (BusinessException be) {
            log(bag, "check_out_activity", "PENDING", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return error(be.errorCode().name(), be.getMessage());
        }
    }

    @Tool(name = "apply_service_certificate", description = "为当前志愿者准备一项「申请服务时长证明」的待确认动作。只生成待确认卡片，不会直接提交；确认后提交申请并进入管理员审核，审核通过后才会签发。日期使用 yyyy-MM-dd，期间按服务日期闭区间统计。")
    public String applyServiceCertificate(
            @ToolParam(description = "证明期间起（yyyy-MM-dd，含当日）") String periodStart,
            @ToolParam(description = "证明期间止（yyyy-MM-dd，含当日）") String periodEnd,
            @ToolParam(description = "用途说明，1–255 个字符") String purpose,
            ToolContext toolContext) {
        PendingActionBag bag = bag(toolContext);
        if (bag == null) return error("INVALID_CONTEXT", "缺少服务端会话上下文");
        if (!bag.enterToolCall()) return error("AI_TOOL_LIMIT_EXCEEDED", "本轮工具调用次数已达上限");
        long t0 = System.nanoTime();
        String redacted = JsonUtil.toJson(compactMap("periodStart", periodStart, "periodEnd", periodEnd, "purpose", "***"));
        if (!bag.reserveWriteIntent("apply_service_certificate")) return writeIntentAlreadyUsed(bag, "apply_service_certificate", redacted, t0);
        try {
            LocalDate start = parseDateRequired(periodStart, "periodStart");
            LocalDate end = parseDateRequired(periodEnd, "periodEnd");
            if (purpose == null || purpose.isBlank() || purpose.trim().length() > 255) {
                return error("VALIDATION_ERROR", "用途说明不能为空，且不超过 255 个字符");
            }
            String p = purpose.trim();
            CertificateService.Candidate candidate = certificateService.precheckApply(bag.userId(), start, end, p);
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("periodStart", start.toString());
            args.put("periodEnd", end.toString());
            args.put("purpose", p);
            String summary = "申请服务时长证明：期间 " + start + " 至 " + end + "，用途「" + p + "」。预计计入有效时长 "
                    + candidate.totalMinutes() + " 分钟（" + candidate.serviceCount() + " 条服务记录）。确认后提交审核，审核通过后才会签发，提交后不会立即签发。";
            return prepareAndReturn(bag, AiToolName.APPLY_SERVICE_CERTIFICATE, args, summary, redacted, t0);
        } catch (BusinessException be) {
            log(bag, "apply_service_certificate", "PENDING", redacted, t0, be.errorCode().name(), be.getMessage(), null);
            return error(be.errorCode().name(), be.getMessage());
        }
    }

    // ------------------------------------------------------------------ 内部辅助

    private String prepareAndReturn(PendingActionBag bag, AiToolName tool, Object args, String summary, String redacted, long t0) {
        AiPendingAction pa = pendingActionService.prepare(bag, tool, args, summary);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "PENDING_CONFIRMATION");
        out.put("actionKey", pa.getActionKey());
        out.put("summary", pa.getSummary());
        out.put("expiresAt", pa.getExpiresAt());
        log(bag, tool.toolName(), "PENDING", redacted, t0, "PENDING_CONFIRMATION", summary, pa.getId());
        return JsonUtil.toJson(out);
    }

    private String writeIntentAlreadyUsed(PendingActionBag bag, String toolName, String redacted, long t0) {
        String msg = "本轮已经有一项待确认的办理，请先确认或取消后再发起新的办理。";
        log(bag, toolName, "PENDING", redacted, t0, "WRITE_INTENT_LIMIT", msg, null);
        return error("WRITE_INTENT_LIMIT", msg);
    }

    private static PendingActionBag bag(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) return null;
        Object o = toolContext.getContext().get("bag");
        return o instanceof PendingActionBag b ? b : null;
    }

    private void log(PendingActionBag bag, String toolName, String mode, String args, long t0, String code, String summary, Long pendingId) {
        pendingActionService.recordInvocation(bag, toolName, mode, args, code, summary, (System.nanoTime() - t0) / 1_000_000L, pendingId);
    }

    private static String error(String code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message == null ? code : message);
        return JsonUtil.toJson(m);
    }

    private static long parseActivityId(String activityId) {
        if (activityId == null || activityId.isBlank()) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少活动 ID");
        try {
            long id = Long.parseLong(activityId.trim());
            if (id <= 0) throw new NumberFormatException("non-positive");
            return id;
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "活动 ID 格式不正确");
        }
    }

    private static LocalDate parseDateRequired(String value, String field) {
        if (value == null || value.isBlank()) throw new BusinessException(ErrorCode.VALIDATION_ERROR, field + " 不能为空，格式 yyyy-MM-dd");
        try {
            return LocalDate.parse(value.trim());
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, field + " 日期格式应为 yyyy-MM-dd");
        }
    }

    private static LocalDate parseDateOrNull(String value, String field) {
        if (value == null || value.isBlank()) return null;
        return parseDateRequired(value, field);
    }

    private static Map<String, Object> compactMap(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i + 1] != null) m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
