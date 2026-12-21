package com.yiqilai.volunteer.controller;

import com.yiqilai.volunteer.ai.AiChatService;
import com.yiqilai.volunteer.common.ApiResponse;
import com.yiqilai.volunteer.common.BusinessException;
import com.yiqilai.volunteer.common.ErrorCode;
import com.yiqilai.volunteer.common.PageResult;
import com.yiqilai.volunteer.common.RequestIds;
import com.yiqilai.volunteer.dto.AiDtos.*;
import com.yiqilai.volunteer.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * AI 助手接口。AI 未启用或模型未配置时，除禁用错误外不影响其他业务接口；
 * 所有请求都以当前登录志愿者身份执行，请求体不接收 userId / role。
 */
@RestController
@RequestMapping("/api/v1/ai")
@PreAuthorize("hasRole('VOLUNTEER')")
public class AiController {
    private final ObjectProvider<AiChatService> chatServices;

    public AiController(ObjectProvider<AiChatService> chatServices) {
        this.chatServices = chatServices;
    }

    private AiChatService service() {
        AiChatService s = chatServices.getIfAvailable();
        if (s == null) throw new BusinessException(ErrorCode.AI_DISABLED);
        return s;
    }

    @PostMapping("/chat")
    public ApiResponse<ChatResponse> chat(@Valid @RequestBody ChatRequest req) {
        return ApiResponse.ok(service().chat(CurrentUser.id(), RequestIds.current(), req));
    }

    @GetMapping("/sessions")
    public ApiResponse<PageResult<SessionView>> sessions(@RequestParam(defaultValue = "1") int page,
                                                         @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service().listSessions(CurrentUser.id(), page, size));
    }

    @GetMapping("/sessions/{sessionKey}/messages")
    public ApiResponse<MessagesView> messages(@PathVariable String sessionKey) {
        return ApiResponse.ok(service().listMessages(CurrentUser.id(), sessionKey));
    }

    @PostMapping("/sessions/{sessionKey}/archive")
    public ApiResponse<SessionView> archive(@PathVariable String sessionKey) {
        return ApiResponse.ok(service().archive(CurrentUser.id(), sessionKey));
    }

    @GetMapping("/pending-actions/{actionKey}")
    public ApiResponse<PendingView> pending(@PathVariable String actionKey) {
        return ApiResponse.ok(service().getPending(CurrentUser.id(), actionKey));
    }

    @PostMapping("/pending-actions/{actionKey}/confirm")
    public ApiResponse<ConfirmResponse> confirm(@PathVariable String actionKey) {
        return ApiResponse.ok(service().confirm(CurrentUser.id(), actionKey));
    }

    @PostMapping("/pending-actions/{actionKey}/cancel")
    public ApiResponse<PendingView> cancel(@PathVariable String actionKey) {
        return ApiResponse.ok(service().cancelPending(CurrentUser.id(), actionKey));
    }
}
