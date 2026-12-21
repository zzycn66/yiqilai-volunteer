package com.yiqilai.volunteer.service;

import com.yiqilai.volunteer.common.CryptoService;
import com.yiqilai.volunteer.common.JsonUtil;
import com.yiqilai.volunteer.common.RequestIds;
import com.yiqilai.volunteer.entity.AuditLog;
import com.yiqilai.volunteer.mapper.AuditLogMapper;
import com.yiqilai.volunteer.security.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.Instant;

@Service
public class AuditService {
    private final AuditLogMapper auditLogMapper;
    private final Clock clock;

    public AuditService(AuditLogMapper auditLogMapper, Clock clock) {
        this.auditLogMapper = auditLogMapper;
        this.clock = clock;
    }

    public void success(Long actorUserId, String action, String resourceType, String resourceId,
                        Object before, Object after) {
        write(actorUserId, action, resourceType, resourceId, "SUCCESS", before, after, null);
    }

    public void failure(Long actorUserId, String action, String resourceType, String resourceId, String reason) {
        write(actorUserId, action, resourceType, resourceId, "FAILURE", null, null, reason);
    }

    private void write(Long actorUserId, String action, String resourceType, String resourceId,
                       String result, Object before, Object after, String reason) {
        AuditLog log = new AuditLog();
        log.setActorUserId(actorUserId);
        log.setActorRole(currentRole());
        log.setAction(action);
        log.setResourceType(resourceType);
        log.setResourceId(resourceId);
        log.setResult(result);
        String requestId = RequestIds.current();
        log.setRequestId(requestId);
        log.setTraceId(requestId);
        log.setBeforeJson(before == null ? null : JsonUtil.toJson(before));
        String afterJson = after == null ? null : JsonUtil.toJson(after);
        if (reason != null) {
            afterJson = JsonUtil.toJson(java.util.Map.of("reason", reason));
        }
        log.setAfterJson(afterJson);
        HttpServletRequest request = currentRequest();
        if (request != null) {
            log.setIpHash(CryptoService.sha256Hex("ip:" + String.valueOf(request.getRemoteAddr())).substring(0, 32));
            String ua = request.getHeader("User-Agent");
            log.setUserAgentHash(ua == null ? null : CryptoService.sha256Hex("ua:" + ua).substring(0, 32));
        }
        log.setCreatedAt(Instant.now(clock));
        auditLogMapper.insert(log);
    }

    private String currentRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) {
            return String.join(",", p.roles());
        }
        return "ANONYMOUS";
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }
}
