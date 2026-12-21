package com.yiqilai.volunteer.ai;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 单轮对话内的工具调用上下文：只存在于服务端内存，模型只看到生成的工具参数，看不到 userId / role。
 * 同时承担每轮工具调用预算、单轮最多一个写意图、本轮已创建待确认动作的追踪（失败时用于撤回尚未发布的动作）。
 */
public final class PendingActionBag {
    public record Prepared(String actionKey, String toolName, String summary, Instant expiresAt, Long pendingId) {}

    private final long userId;
    private final long sessionId;
    private final String sessionKey;
    private final String requestId;
    private final int maxToolCalls;
    private final List<Prepared> prepared = new ArrayList<>();
    private final List<Long> createdPendingIds = new ArrayList<>();
    private int toolCalls;
    private boolean exceeded;
    private String writeToolName;

    public PendingActionBag(long userId, long sessionId, String sessionKey, String requestId, int maxToolCalls) {
        this.userId = userId;
        this.sessionId = sessionId;
        this.sessionKey = sessionKey;
        this.requestId = requestId;
        this.maxToolCalls = maxToolCalls;
    }

    public long userId() { return userId; }
    public long sessionId() { return sessionId; }
    public String sessionKey() { return sessionKey; }
    public String requestId() { return requestId; }

    /** 每次真正进入工具方法时调用；超出预算返回 false 并标记本轮超限。 */
    public synchronized boolean enterToolCall() {
        toolCalls++;
        if (toolCalls > maxToolCalls) {
            exceeded = true;
            return false;
        }
        return true;
    }

    public synchronized boolean exceeded() { return exceeded; }

    /** 本轮最多一个写意图；已有写意图时返回 false。 */
    public synchronized boolean reserveWriteIntent(String toolName) {
        if (writeToolName != null) return false;
        writeToolName = toolName;
        return true;
    }

    public synchronized void addPrepared(Prepared p) {
        boolean exists = prepared.stream().anyMatch(x -> x.actionKey().equals(p.actionKey()));
        if (!exists) prepared.add(p);
    }

    public synchronized void markCreated(Long pendingId) {
        createdPendingIds.add(pendingId);
    }

    public synchronized List<Prepared> prepared() {
        return Collections.unmodifiableList(new ArrayList<>(prepared));
    }

    public synchronized List<Long> createdPendingIds() {
        return new ArrayList<>(createdPendingIds);
    }
}
