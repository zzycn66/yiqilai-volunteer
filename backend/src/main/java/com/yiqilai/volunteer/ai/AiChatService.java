package com.yiqilai.volunteer.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.JsonUtil;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.config.AppProperties;
import com.yiqilai.volunteer.dto.AiDtos.*;
import com.yiqilai.volunteer.entity.AiChatMessage;
import com.yiqilai.volunteer.entity.AiChatSession;
import com.yiqilai.volunteer.entity.AiPendingAction;
import com.yiqilai.volunteer.mapper.AiChatMessageMapper;
import com.yiqilai.volunteer.mapper.AiChatSessionMapper;
import com.yiqilai.volunteer.mapper.AiPendingActionMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AI 对话编排：限流 → 并发控制 → 会话隔离 → 加载最近历史 → 调用模型（仅暴露 7 个工具）→ 保存最终回答。
 * 工具调用的中间消息只在当前模型调用内使用，不作为后续轮次历史回放。
 */
@Service
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
public class AiChatService {
    private final ChatClient chatClient;
    private final AiVolunteerTools tools;
    private final AiPendingActionService pendingService;
    private final AiPendingConfirmService confirmService;
    private final AiChatSessionMapper sessionMapper;
    private final AiChatMessageMapper messageMapper;
    private final AiPendingActionMapper pendingMapper;
    private final AppProperties props;
    private final Clock clock;
    private final String systemPrompt;

    private final ConcurrentHashMap<Long, ArrayDeque<Long>> userHits = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, AtomicInteger> userRunning = new ConcurrentHashMap<>();
    private final Semaphore globalPermits;

    public AiChatService(ObjectProvider<ChatClient.Builder> builderProvider, AiVolunteerTools tools,
                         AiPendingActionService pendingService, AiPendingConfirmService confirmService,
                         AiChatSessionMapper sessionMapper, AiChatMessageMapper messageMapper,
                         AiPendingActionMapper pendingMapper, AppProperties props, Clock clock) {
        ChatClient.Builder builder = builderProvider.getIfAvailable();
        this.chatClient = builder == null ? null : builder.build();
        this.tools = tools;
        this.pendingService = pendingService;
        this.confirmService = confirmService;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.pendingMapper = pendingMapper;
        this.props = props;
        this.clock = clock;
        this.systemPrompt = loadPrompt();
        this.globalPermits = new Semaphore(Math.max(1, props.getAi().getGlobalMaxConcurrent()), true);
    }

    private static String loadPrompt() {
        try (InputStream in = new ClassPathResource("ai/system-prompt.txt").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing AI system prompt resource", e);
        }
    }

    // ------------------------------------------------------------------ chat

    public ChatResponse chat(long userId, String requestId, ChatRequest req) {
        if (chatClient == null) throw new BusinessException(ErrorCode.AI_DISABLED);
        String message = req.message() == null ? "" : req.message().trim();
        if (message.isEmpty()) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请输入你想咨询或办理的内容");
        if (message.length() > props.getAi().getMaxInputChars()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "消息过长，请控制在 " + props.getAi().getMaxInputChars() + " 字以内");
        }
        checkRate(userId);
        AtomicInteger running = userRunning.computeIfAbsent(userId, k -> new AtomicInteger());
        if (running.incrementAndGet() > props.getAi().getUserMaxConcurrentChats()) {
            running.decrementAndGet();
            throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
        }
        if (!globalPermits.tryAcquire()) {
            running.decrementAndGet();
            throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
        }
        try {
            return doChat(userId, requestId, message, req.sessionKey());
        } finally {
            globalPermits.release();
            running.decrementAndGet();
        }
    }

    private ChatResponse doChat(long userId, String requestId, String message, String requestedSessionKey) {
        Instant now = clock.instant();
        AiChatSession session;
        if (requestedSessionKey != null && !requestedSessionKey.isBlank()) {
            session = sessionMapper.selectByKeyAndUser(requestedSessionKey.trim(), userId);
            if (session == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "会话不存在或你暂无权限访问");
            if (!"ACTIVE".equals(session.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "该会话已归档，请开启新对话");
            }
        } else {
            session = createSession(userId, message, now);
        }

        // 历史只取最近 N 条 USER / 最终 ASSISTANT 文本。
        List<AiChatMessage> recent = messageMapper.selectList(new LambdaQueryWrapper<AiChatMessage>()
                .eq(AiChatMessage::getSessionId, session.getId())
                .in(AiChatMessage::getRole, "USER", "ASSISTANT")
                .orderByDesc(AiChatMessage::getSeqNo)
                .last("LIMIT " + Math.max(2, props.getAi().getMaxHistoryMessages())));
        Collections.reverse(recent);
        List<Message> history = new ArrayList<>();
        for (AiChatMessage m : recent) {
            String text = truncate(m.getContent(), "USER".equals(m.getRole()) ? 2000 : 4000);
            if (text == null || text.isBlank()) continue;
            if ("USER".equals(m.getRole())) history.add(new UserMessage(text));
            else history.add(new AssistantMessage(text));
        }
        history.add(new UserMessage(message));

        // 先保存 USER 原文（仅在确认已通过校验后），再调用模型。
        appendMessage(session.getId(), "USER", message, null, now);
        sessionMapper.touch(session.getId(), now);

        PendingActionBag bag = new PendingActionBag(userId, session.getId(), session.getSessionKey(), requestId,
                props.getAi().getMaxToolCallsPerTurn());
        String reply;
        try {
            reply = chatClient.prompt()
                    .system(systemPrompt)
                    .messages(history)
                    .toolCallbacks(ToolCallbacks.from(tools))
                    .toolContext(Map.of("bag", bag))
                    .call()
                    .content();
        } catch (BusinessException be) {
            pendingService.cancelUnpublished(bag);
            throw be;
        } catch (RuntimeException e) {
            pendingService.cancelUnpublished(bag);
            throw mapModelFailure(e);
        }
        if (bag.exceeded()) {
            pendingService.cancelUnpublished(bag);
            throw new BusinessException(ErrorCode.AI_TOOL_LIMIT_EXCEEDED);
        }
        if (reply == null || reply.isBlank()) {
            pendingService.cancelUnpublished(bag);
            throw new BusinessException(ErrorCode.AI_EMPTY_RESPONSE);
        }
        Instant doneAt = clock.instant();
        appendMessage(session.getId(), "ASSISTANT", reply, null, doneAt);
        sessionMapper.touch(session.getId(), doneAt);

        List<PendingCard> cards = new ArrayList<>();
        for (PendingActionBag.Prepared p : bag.prepared()) {
            cards.add(new PendingCard(p.actionKey(), p.toolName(), p.summary(), p.expiresAt()));
        }
        return new ChatResponse(session.getSessionKey(), requestId, reply,
                cards.isEmpty() ? "ANSWERED" : "CONFIRMATION_REQUIRED", cards);
    }

    private AiChatSession createSession(long userId, String message, Instant now) {
        int maxActive = Math.max(1, props.getAi().getMaxActiveSessions());
        long active = sessionMapper.selectCount(new LambdaQueryWrapper<AiChatSession>()
                .eq(AiChatSession::getUserId, userId).eq(AiChatSession::getStatus, "ACTIVE"));
        if (active >= maxActive) {
            long overflow = active - maxActive + 1;
            List<AiChatSession> oldest = sessionMapper.selectList(new LambdaQueryWrapper<AiChatSession>()
                    .eq(AiChatSession::getUserId, userId).eq(AiChatSession::getStatus, "ACTIVE")
                    .orderByAsc(AiChatSession::getLastActiveAt).orderByAsc(AiChatSession::getId)
                    .last("LIMIT " + overflow));
            for (AiChatSession s : oldest) sessionMapper.archive(s.getId());
        }
        AiChatSession s = new AiChatSession();
        s.setSessionKey(UUID.randomUUID().toString());
        s.setUserId(userId);
        String title = message.replaceAll("\\s+", " ").trim();
        s.setTitle(title.length() > 30 ? title.substring(0, 30) + "…" : title);
        s.setStatus("ACTIVE");
        s.setLastActiveAt(now);
        s.setCreatedAt(now);
        s.setUpdatedAt(now);
        sessionMapper.insert(s);
        return s;
    }

    private void appendMessage(Long sessionId, String role, String content, Long pendingActionId, Instant now) {
        int seq = messageMapper.maxSeqNo(sessionId) + 1;
        AiChatMessage m = new AiChatMessage();
        m.setSessionId(sessionId);
        m.setSeqNo(seq);
        m.setRole(role);
        m.setContent(content);
        m.setPendingActionId(pendingActionId);
        m.setCreatedAt(now);
        messageMapper.insert(m);
    }

    private void checkRate(long userId) {
        long now = System.currentTimeMillis();
        ArrayDeque<Long> hits = userHits.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && now - hits.peekFirst() >= 86_400_000L) hits.pollFirst();
            int day = hits.size();
            int minute = 0;
            for (Iterator<Long> it = hits.descendingIterator(); it.hasNext(); ) {
                if (now - it.next() < 60_000L) minute++; else break;
            }
            if (minute >= props.getAi().getUserMaxChatsPerMinute() || day >= props.getAi().getUserMaxChatsPerDay()) {
                throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
            }
            hits.addLast(now);
        }
        if (userHits.size() > 50_000) userHits.clear();
    }

    private BusinessException mapModelFailure(RuntimeException e) {
        Throwable t = e;
        boolean timeout = false;
        StringBuilder chain = new StringBuilder();
        int depth = 0;
        while (t != null && depth++ < 12) {
            if (t instanceof java.net.SocketTimeoutException || t instanceof TimeoutException
                    || t instanceof java.net.http.HttpTimeoutException || t instanceof InterruptedException) {
                timeout = true;
            }
            String n = t.getClass().getSimpleName();
            String msg = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (n.contains("Timeout") || msg.contains("timed out") || msg.contains("read timeout") || msg.contains("timeout")) timeout = true;
            chain.append(n).append(' ').append(msg).append(" | ");
            if (t.getCause() == t) break;
            t = t.getCause();
        }
        // 业务性 4xx（鉴权失败、模型不存在等）统一视为上游不可用，不向用户泄露内部细节。
        String text = chain.toString();
        if (text.contains("429") || text.contains("too many requests")) {
            return new BusinessException(ErrorCode.AI_UPSTREAM_UNAVAILABLE, "助手当前请求较多，请稍后再试。");
        }
        if (timeout) return new BusinessException(ErrorCode.AI_UPSTREAM_TIMEOUT);
        return new BusinessException(ErrorCode.AI_UPSTREAM_UNAVAILABLE);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    // ------------------------------------------------------------------ sessions & pending queries

    public PageResult<SessionView> listSessions(long userId, int page, int size) {
        int p = Math.max(1, page);
        int s = Math.min(100, Math.max(1, size));
        Page<AiChatSession> pg = sessionMapper.selectPage(new Page<>(p, s), new LambdaQueryWrapper<AiChatSession>()
                .eq(AiChatSession::getUserId, userId)
                .orderByDesc(AiChatSession::getLastActiveAt).orderByDesc(AiChatSession::getId));
        List<SessionView> items = pg.getRecords().stream()
                .map(x -> new SessionView(x.getSessionKey(), x.getTitle(), x.getStatus(), x.getLastActiveAt(), x.getCreatedAt()))
                .toList();
        return PageResult.of(items, p, s, pg.getTotal());
    }

    public MessagesView listMessages(long userId, String sessionKey) {
        AiChatSession session = sessionMapper.selectByKeyAndUser(sessionKey, userId);
        if (session == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "会话不存在或你暂无权限访问");
        List<AiChatMessage> rows = messageMapper.selectList(new LambdaQueryWrapper<AiChatMessage>()
                .eq(AiChatMessage::getSessionId, session.getId())
                .in(AiChatMessage::getRole, "USER", "ASSISTANT")
                .orderByAsc(AiChatMessage::getSeqNo));
        List<MessageView> items = rows.stream()
                .map(m -> new MessageView(String.valueOf(m.getId()), m.getRole(), m.getContent(), m.getPendingActionId(), m.getCreatedAt()))
                .toList();
        expireDueForSession(userId, session.getId());
        List<AiPendingAction> pending = pendingMapper.selectList(new LambdaQueryWrapper<AiPendingAction>()
                .eq(AiPendingAction::getUserId, userId).eq(AiPendingAction::getSessionId, session.getId())
                .eq(AiPendingAction::getStatus, "PENDING")
                .orderByAsc(AiPendingAction::getCreatedAt));
        List<PendingCard> cards = pending.stream()
                .map(x -> new PendingCard(x.getActionKey(), x.getToolName(), x.getSummary(), x.getExpiresAt()))
                .toList();
        return new MessagesView(session.getSessionKey(), session.getTitle(), session.getStatus(), items, cards);
    }

    private void expireDueForSession(long userId, long sessionId) {
        Instant now = clock.instant();
        List<AiPendingAction> due = pendingMapper.selectList(new LambdaQueryWrapper<AiPendingAction>()
                .eq(AiPendingAction::getUserId, userId).eq(AiPendingAction::getSessionId, sessionId)
                .eq(AiPendingAction::getStatus, "PENDING").lt(AiPendingAction::getExpiresAt, now));
        for (AiPendingAction pa : due) pendingMapper.markExpired(pa.getId());
    }

    public SessionView archive(long userId, String sessionKey) {
        AiChatSession session = sessionMapper.selectByKeyAndUser(sessionKey, userId);
        if (session == null) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "会话不存在或你暂无权限访问");
        if ("ACTIVE".equals(session.getStatus())) sessionMapper.archive(session.getId());
        session.setStatus("ARCHIVED");
        return new SessionView(session.getSessionKey(), session.getTitle(), session.getStatus(), session.getLastActiveAt(), session.getCreatedAt());
    }

    public PendingView getPending(long userId, String actionKey) {
        AiPendingAction pa = pendingService.getOwn(userId, actionKey);
        return new PendingView(pa.getActionKey(), pa.getToolName(), pa.getSummary(), pa.getStatus(), pa.getExpiresAt(),
                parseJsonQuietly(pa.getArgsJson()), parseJsonQuietly(pa.getResultJson()), pa.getErrorCode(), pa.getErrorMessage(),
                pa.getCreatedAt(), pa.getConfirmedAt(), pa.getUpdatedAt());
    }

    public PendingView cancelPending(long userId, String actionKey) {
        AiPendingAction pa = pendingService.cancel(userId, actionKey);
        return new PendingView(pa.getActionKey(), pa.getToolName(), pa.getSummary(), pa.getStatus(), pa.getExpiresAt(),
                parseJsonQuietly(pa.getArgsJson()), parseJsonQuietly(pa.getResultJson()), pa.getErrorCode(), pa.getErrorMessage(),
                pa.getCreatedAt(), pa.getConfirmedAt(), pa.getUpdatedAt());
    }

    public ConfirmResponse confirm(long userId, String actionKey) {
        AiPendingConfirmService.ConfirmOutcome out = confirmService.confirm(userId, actionKey);
        return new ConfirmResponse(out.actionKey(), out.status(), out.toolName(), out.result(), out.executedAt());
    }

    private static Object parseJsonQuietly(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            ObjectMapper mapper = JsonUtil.mapper();
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return null;
        }
    }
}
