package com.yiqilai.volunteer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;
import java.time.LocalDate;

@TableName("ai_tool_invocation")
public class AiToolInvocation {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String requestId;
    private Long sessionId;
    private Long userId;
    private String toolName;
    private String toolVersion;
    private String mode;
    private String argsRedacted;
    private String resultCode;
    private String resultSummary;
    private Integer durationMs;
    private Long pendingActionId;
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long sessionId) { this.sessionId = sessionId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }
    public String getToolVersion() { return toolVersion; }
    public void setToolVersion(String toolVersion) { this.toolVersion = toolVersion; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getArgsRedacted() { return argsRedacted; }
    public void setArgsRedacted(String argsRedacted) { this.argsRedacted = argsRedacted; }
    public String getResultCode() { return resultCode; }
    public void setResultCode(String resultCode) { this.resultCode = resultCode; }
    public String getResultSummary() { return resultSummary; }
    public void setResultSummary(String resultSummary) { this.resultSummary = resultSummary; }
    public Integer getDurationMs() { return durationMs; }
    public void setDurationMs(Integer durationMs) { this.durationMs = durationMs; }
    public Long getPendingActionId() { return pendingActionId; }
    public void setPendingActionId(Long pendingActionId) { this.pendingActionId = pendingActionId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}