package com.yiqilai.volunteer.ai;

import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.CryptoService;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.JsonUtil;
import com.yiqilai.volunteer.config.AppProperties;
import com.yiqilai.volunteer.entity.AiPendingAction;
import com.yiqilai.volunteer.entity.AiToolInvocation;
import com.yiqilai.volunteer.mapper.AiPendingActionMapper;
import com.yiqilai.volunteer.mapper.AiToolInvocationMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** AI 写意图的准备、查询、取消与工具调用留痕。只操作 ai_* 表，从不直接写业务表。 */
@Service
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
public class AiPendingActionService {
    private final AiPendingActionMapper pendingMapper;
    private final AiToolInvocationMapper invocationMapper;
    private final AppProperties props;
    private final Clock clock;

    public AiPendingActionService(AiPendingActionMapper pendingMapper, AiToolInvocationMapper invocationMapper,
                                  AppProperties props, Clock clock) {
        this.pendingMapper = pendingMapper;
        this.invocationMapper = invocationMapper;
        this.props = props;
        this.clock = clock;
    }

    /**
     * 为写工具创建（或复用）待确认动作。同用户同会话中 intent_hash 相同且仍 PENDING 的动作直接复用；
     * 不同会话不复用。不触碰任何业务表。
     */
    public AiPendingAction prepare(PendingActionBag bag, AiToolName tool, Object args, String summary) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(props.getAi().getPendingActionTtl());
        String canonicalArgs = JsonUtil.canonical(args);
        String normalizedTool = tool.toolName();
        long bucket = Math.floorDiv(expiresAt.toEpochMilli() + 1_800_000L - 1, 1_800_000L);
        String intentHash = CryptoService.sha256Hex(bag.userId() + "|" + normalizedTool + "|" + canonicalArgs + "|" + bucket);

        AiPendingAction reusable = pendingMapper.selectReusable(bag.userId(), bag.sessionId(), normalizedTool, intentHash);
        if (reusable != null) {
            if (reusable.getExpiresAt().isAfter(now)) {
                bag.addPrepared(new PendingActionBag.Prepared(reusable.getActionKey(), reusable.getToolName(),
                        reusable.getSummary(), reusable.getExpiresAt(), reusable.getId()));
                return reusable;
            }
            pendingMapper.markExpired(reusable.getId());
        }

        AiPendingAction pa = new AiPendingAction();
        String actionKey = UUID.randomUUID().toString();
        pa.setActionKey(actionKey);
        pa.setSessionId(bag.sessionId());
        pa.setUserId(bag.userId());
        pa.setToolName(normalizedTool);
        pa.setIntentHash(intentHash);
        pa.setArgsJson(JsonUtil.toJson(args));
        String s = summary == null ? "" : summary;
        pa.setSummary(s.length() > 1000 ? s.substring(0, 1000) : s);
        pa.setStatus("PENDING");
        pa.setIdempotencyKey(actionKey);
        pa.setExpiresAt(expiresAt);
        pa.setCreatedAt(now);
        pa.setUpdatedAt(now);
        pendingMapper.insert(pa);
        bag.addPrepared(new PendingActionBag.Prepared(pa.getActionKey(), pa.getToolName(), pa.getSummary(), pa.getExpiresAt(), pa.getId()));
        bag.markCreated(pa.getId());
        return pa;
    }

    /** 查询本人的待确认动作；过期惰性标记 EXPIRED。非本人或不存在统一 404。 */
    public AiPendingAction getOwn(long userId, String actionKey) {
        AiPendingAction pa = pendingMapper.selectByActionKey(actionKey);
        if (pa == null || pa.getUserId() == null || pa.getUserId() != userId) {
            throw new BusinessException(ErrorCode.PENDING_ACTION_NOT_FOUND);
        }
        if ("PENDING".equals(pa.getStatus()) && !pa.getExpiresAt().isAfter(clock.instant())) {
            pendingMapper.markExpired(pa.getId());
            pa.setStatus("EXPIRED");
        }
        return pa;
    }

    public AiPendingAction cancel(long userId, String actionKey) {
        AiPendingAction pa = pendingMapper.selectByActionKey(actionKey);
        if (pa == null || pa.getUserId() == null || pa.getUserId() != userId) {
            throw new BusinessException(ErrorCode.PENDING_ACTION_NOT_FOUND);
        }
        if ("CANCELLED".equals(pa.getStatus())) return pa;
        if ("EXPIRED".equals(pa.getStatus())) throw new BusinessException(ErrorCode.PENDING_ACTION_EXPIRED);
        if ("CONFIRMED".equals(pa.getStatus()) || "FAILED".equals(pa.getStatus())) {
            throw new BusinessException(ErrorCode.PENDING_ACTION_STATE_CONFLICT);
        }
        if (!pa.getExpiresAt().isAfter(clock.instant())) {
            pendingMapper.markExpired(pa.getId());
            throw new BusinessException(ErrorCode.PENDING_ACTION_EXPIRED);
        }
        int changed = pendingMapper.markCancelled(pa.getId());
        if (changed == 0) {
            AiPendingAction latest = pendingMapper.selectById(pa.getId());
            if (latest != null && "CANCELLED".equals(latest.getStatus())) return latest;
            throw new BusinessException(ErrorCode.PENDING_ACTION_STATE_CONFLICT);
        }
        pa.setStatus("CANCELLED");
        return pa;
    }

    /** 定时任务：把到期的 PENDING 动作标记为 EXPIRED。 */
    public int expireDue() {
        Instant now = clock.instant();
        List<Long> ids = pendingMapper.findExpiredIds(now);
        int n = 0;
        for (Long id : ids) n += pendingMapper.markExpired(id);
        return n;
    }

    /** 清理 30 天前已终结（EXPIRED/CANCELLED/FAILED）的待确认动作。 */
    public int cleanupTerminal() {
        return pendingMapper.cleanupTerminal(clock.instant().minusSeconds(30L * 24 * 3600));
    }

    /** 某轮模型调用失败时，取消本轮新建且仍未确认的动作。 */
    public void cancelUnpublished(PendingActionBag bag) {
        if (bag == null) return;
        for (Long id : bag.createdPendingIds()) pendingMapper.markCancelled(id);
    }

    /** 确认/取消等非对话轮次的留痕直接写入。 */
    public void recordInvocationDirect(AiToolInvocation inv) {
        invocationMapper.insert(inv);
    }

    public void recordInvocation(PendingActionBag bag, String toolName, String mode, String argsRedacted,
                                 String resultCode, String resultSummary, long durationMs, Long pendingActionId) {
        try {
            AiToolInvocation inv = new AiToolInvocation();
            inv.setRequestId(bag.requestId());
            inv.setSessionId(bag.sessionId());
            inv.setUserId(bag.userId());
            inv.setToolName(toolName == null ? "unknown" : (toolName.length() > 64 ? toolName.substring(0, 64) : toolName));
            inv.setToolVersion("v1");
            inv.setMode(mode);
            String a = argsRedacted == null ? "{}" : argsRedacted;
            inv.setArgsRedacted(a.length() > 500 ? a.substring(0, 500) : a);
            inv.setResultCode(resultCode);
            String s = resultSummary == null ? "" : resultSummary;
            inv.setResultSummary(s.length() > 1000 ? s.substring(0, 1000) : s);
            inv.setDurationMs((int) Math.min(Integer.MAX_VALUE, durationMs));
            inv.setPendingActionId(pendingActionId);
            inv.setCreatedAt(clock.instant());
            invocationMapper.insert(inv);
        } catch (RuntimeException ignored) {
            // 留痕失败不影响主流程
        }
    }
}
