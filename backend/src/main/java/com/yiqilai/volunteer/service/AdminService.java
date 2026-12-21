package com.yiqilai.volunteer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yiqilai.volunteer.common.*;
import com.yiqilai.volunteer.entity.*;
import com.yiqilai.volunteer.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class AdminService {
    private final VolunteerProfileMapper profileMapper;
    private final SysUserMapper userMapper;
    private final AuditLogMapper auditLogMapper;
    private final AuthRefreshTokenMapper refreshTokenMapper;
    private final CryptoService crypto;
    private final AuditService auditService;
    private final Clock clock;

    public AdminService(VolunteerProfileMapper profileMapper, SysUserMapper userMapper, AuditLogMapper auditLogMapper,
                        AuthRefreshTokenMapper refreshTokenMapper, CryptoService crypto, AuditService auditService, Clock clock) {
        this.profileMapper = profileMapper;
        this.userMapper = userMapper;
        this.auditLogMapper = auditLogMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.crypto = crypto;
        this.auditService = auditService;
        this.clock = clock;
    }

    public record AdminVolunteerItem(String id, String userId, String username, String displayName, String volunteerNo,
                                     String realNameMasked, String mobileMasked, String skills, String serviceArea,
                                     String status, long totalMinutes, Instant verifiedAt, Instant createdAt) {}

    public record AdminUserItem(String id, String username, String displayName, String email, String status,
                                List<String> roles, Instant lastLoginAt, Instant lockedUntil, Instant createdAt) {}

    public record AdminAuditItem(String id, String actorUserId, String actorRole, String action, String resourceType,
                                 String resourceId, String result, String requestId, String traceId,
                                 String beforeJson, String afterJson, Instant createdAt) {}

    public PageResult<AdminVolunteerItem> listVolunteers(String status, String keyword, int page, int size) {
        LambdaQueryWrapper<VolunteerProfile> w = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) w.eq(VolunteerProfile::getStatus, status.trim());
        if (keyword != null && !keyword.isBlank()) {
            String k = keyword.trim();
            String normalized = CryptoService.normalizeMobile(k);
            if (normalized != null && normalized.matches("\\d{11}")) {
                w.eq(VolunteerProfile::getMobileHash, crypto.blindIndex(normalized));
            } else {
                String like = "%" + ActivityService.escapeLike(k) + "%";
                w.apply("volunteer_no LIKE {0} ESCAPE '!'", like);
            }
        }
        w.orderByDesc(VolunteerProfile::getCreatedAt).orderByDesc(VolunteerProfile::getId);
        Page<VolunteerProfile> p = profileMapper.selectPage(new Page<>(page, size), w);
        List<AdminVolunteerItem> items = new ArrayList<>();
        for (VolunteerProfile prof : p.getRecords()) {
            SysUser u = userMapper.selectById(prof.getUserId());
            items.add(new AdminVolunteerItem(String.valueOf(prof.getId()), String.valueOf(prof.getUserId()),
                    u == null ? null : u.getUsername(), u == null ? null : u.getDisplayName(), prof.getVolunteerNo(),
                    maskedRealName(prof), CryptoService.maskMobile(prof.getMobileLast4()), prof.getSkills(), prof.getServiceArea(),
                    prof.getStatus(), prof.getTotalMinutes() == null ? 0 : prof.getTotalMinutes(), prof.getVerifiedAt(), prof.getCreatedAt()));
        }
        return PageResult.of(items, page, size, p.getTotal());
    }

    private String maskedRealName(VolunteerProfile prof) {
        if (prof.getRealNameEnc() == null) return null;
        try {
            return CryptoService.maskName(crypto.decrypt(prof.getRealNameEnc(), "profile.realName"));
        } catch (Exception e) {
            return null;
        }
    }

    @Transactional
    public AdminVolunteerItem verify(long actorId, long profileId) {
        VolunteerProfile prof = profileMapper.lockById(profileId);
        if (prof == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        if ("ACTIVE".equals(prof.getStatus())) return toItem(prof);
        if (!"PENDING".equals(prof.getStatus())) throw new BusinessException(ErrorCode.PROFILE_STATE_CONFLICT);
        Instant now = Instant.now(clock);
        if (profileMapper.verifyPending(profileId, now) != 1) throw new BusinessException(ErrorCode.PROFILE_STATE_CONFLICT);
        prof.setStatus("ACTIVE");
        prof.setVerifiedAt(now);
        auditService.success(actorId, "VOLUNTEER_VERIFY", "volunteer_profile", String.valueOf(profileId),
                Map.of("status", "PENDING"), Map.of("status", "ACTIVE"));
        return toItem(prof);
    }

    @Transactional
    public AdminVolunteerItem changeStatus(long actorId, long profileId, String after, String reason) {
        if (reason == null || reason.isBlank()) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请填写变更原因");
        if (!"ACTIVE".equals(after) && !"SUSPENDED".equals(after)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "档案状态只能变更为 ACTIVE 或 SUSPENDED");
        }
        VolunteerProfile prof = profileMapper.lockById(profileId);
        if (prof == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        if (after.equals(prof.getStatus())) return toItem(prof);
        if ("PENDING".equals(prof.getStatus())) throw new BusinessException(ErrorCode.PROFILE_STATE_CONFLICT, "待审核档案请先完成审核");
        if (profileMapper.changeStatus(profileId, prof.getStatus(), after) != 1) throw new BusinessException(ErrorCode.PROFILE_STATE_CONFLICT);
        String before = prof.getStatus();
        prof.setStatus(after);
        auditService.success(actorId, "VOLUNTEER_STATUS_CHANGE", "volunteer_profile", String.valueOf(profileId),
                Map.of("status", before), Map.of("status", after, "reason", reason.trim()));
        return toItem(prof);
    }

    private AdminVolunteerItem toItem(VolunteerProfile prof) {
        SysUser u = userMapper.selectById(prof.getUserId());
        return new AdminVolunteerItem(String.valueOf(prof.getId()), String.valueOf(prof.getUserId()),
                u == null ? null : u.getUsername(), u == null ? null : u.getDisplayName(), prof.getVolunteerNo(),
                maskedRealName(prof), CryptoService.maskMobile(prof.getMobileLast4()), prof.getSkills(), prof.getServiceArea(),
                prof.getStatus(), prof.getTotalMinutes() == null ? 0 : prof.getTotalMinutes(), prof.getVerifiedAt(), prof.getCreatedAt());
    }

    public PageResult<AdminUserItem> listUsers(String keyword, String status, int page, int size) {
        LambdaQueryWrapper<SysUser> w = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) w.eq(SysUser::getStatus, status.trim());
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + ActivityService.escapeLike(keyword.trim()) + "%";
            w.apply("(username LIKE {0} ESCAPE '!' OR display_name LIKE {0} ESCAPE '!')", like);
        }
        w.orderByAsc(SysUser::getId);
        Page<SysUser> p = userMapper.selectPage(new Page<>(page, size), w);
        List<AdminUserItem> items = new ArrayList<>();
        for (SysUser u : p.getRecords()) {
            items.add(new AdminUserItem(String.valueOf(u.getId()), u.getUsername(), u.getDisplayName(), u.getEmail(), u.getStatus(),
                    userMapper.selectRoleCodes(u.getId()), u.getLastLoginAt(), u.getLockedUntil(), u.getCreatedAt()));
        }
        return PageResult.of(items, page, size, p.getTotal());
    }

    @Transactional
    public AdminUserItem disableUser(long actorId, long userId) {
        if (actorId == userId) throw new BusinessException(ErrorCode.USER_STATE_CONFLICT, "不能停用当前登录的管理员账号");
        SysUser u = userMapper.selectById(userId);
        if (u == null) throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        if ("DISABLED".equals(u.getStatus())) return toUserItem(u);
        u.setStatus("DISABLED");
        u.setUpdatedAt(Instant.now(clock));
        userMapper.updateById(u);
        refreshTokenMapper.update(null, new LambdaUpdateWrapper<AuthRefreshToken>()
                .eq(AuthRefreshToken::getUserId, userId).eq(AuthRefreshToken::getStatus, "ACTIVE")
                .set(AuthRefreshToken::getStatus, "REVOKED"));
        auditService.success(actorId, "USER_DISABLE", "sys_user", String.valueOf(userId), Map.of("status", "ACTIVE"), Map.of("status", "DISABLED"));
        return toUserItem(u);
    }

    private AdminUserItem toUserItem(SysUser u) {
        return new AdminUserItem(String.valueOf(u.getId()), u.getUsername(), u.getDisplayName(), u.getEmail(), u.getStatus(),
                userMapper.selectRoleCodes(u.getId()), u.getLastLoginAt(), u.getLockedUntil(), u.getCreatedAt());
    }

    public PageResult<AdminAuditItem> listAuditLogs(String action, String resourceType, String resourceId, Long actorUserId,
                                                    Instant from, Instant to, int page, int size) {
        LambdaQueryWrapper<AuditLog> w = new LambdaQueryWrapper<>();
        if (action != null && !action.isBlank()) w.eq(AuditLog::getAction, action.trim());
        if (resourceType != null && !resourceType.isBlank()) w.eq(AuditLog::getResourceType, resourceType.trim());
        if (resourceId != null && !resourceId.isBlank()) w.eq(AuditLog::getResourceId, resourceId.trim());
        if (actorUserId != null) w.eq(AuditLog::getActorUserId, actorUserId);
        if (from != null) w.ge(AuditLog::getCreatedAt, from);
        if (to != null) w.le(AuditLog::getCreatedAt, to);
        w.orderByDesc(AuditLog::getId);
        Page<AuditLog> p = auditLogMapper.selectPage(new Page<>(page, size), w);
        List<AdminAuditItem> items = p.getRecords().stream().map(l -> new AdminAuditItem(String.valueOf(l.getId()),
                l.getActorUserId() == null ? null : String.valueOf(l.getActorUserId()), l.getActorRole(), l.getAction(),
                l.getResourceType(), l.getResourceId(), l.getResult(), l.getRequestId(), l.getTraceId(), l.getBeforeJson(),
                l.getAfterJson(), l.getCreatedAt())).toList();
        return PageResult.of(items, page, size, p.getTotal());
    }
}
