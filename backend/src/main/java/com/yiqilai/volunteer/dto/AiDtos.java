package com.yiqilai.volunteer.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;
import java.util.List;

public final class AiDtos {
    private AiDtos() {}

    public record ChatRequest(@NotBlank String message, String sessionKey) {}

    public record PendingCard(String actionKey, String toolName, String summary, Instant expiresAt) {}

    public record ChatResponse(String sessionKey, String requestId, String reply, String status,
                               List<PendingCard> pendingActions) {}

    public record SessionView(String sessionKey, String title, String status, Instant lastActiveAt, Instant createdAt) {}

    public record MessageView(String id, String role, String content, Long pendingActionId, Instant createdAt) {}

    public record MessagesView(String sessionKey, String title, String status, List<MessageView> items,
                               List<PendingCard> pendingActions) {}

    public record PendingView(String actionKey, String toolName, String summary, String status, Instant expiresAt,
                              Object args, Object result, String errorCode, String errorMessage,
                              Instant createdAt, Instant confirmedAt, Instant cancelledAt) {}

    public record ConfirmResponse(String actionKey, String status, String toolName, Object result, Instant executedAt) {}
}
