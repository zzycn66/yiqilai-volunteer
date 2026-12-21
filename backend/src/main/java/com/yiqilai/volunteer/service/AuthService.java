package com.yiqilai.volunteer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yiqilai.volunteer.common.*;
import com.yiqilai.volunteer.config.AppProperties;
import com.yiqilai.volunteer.dto.AuthDtos.*;
import com.yiqilai.volunteer.entity.AuthRefreshToken;
import com.yiqilai.volunteer.entity.SysUser;
import com.yiqilai.volunteer.entity.VolunteerProfile;
import com.yiqilai.volunteer.mapper.AuthRefreshTokenMapper;
import com.yiqilai.volunteer.mapper.SysUserMapper;
import com.yiqilai.volunteer.mapper.VolunteerProfileMapper;
import com.yiqilai.volunteer.security.AuthPrincipal;
import com.yiqilai.volunteer.security.JwtService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {
    private static final Set<String> WEAK_PASSWORDS = Set.of(
            "12345678", "123456789", "1234567890", "password", "password1", "password123",
            "qwerty123", "1q2w3e4r", "abc12345", "admin123", "iloveyou", "11111111", "00000000",
            "yiqilai123", "volunteer123");
    private static final java.util.regex.Pattern MOBILE = java.util.regex.Pattern.compile("^1[3-9]\\d{9}$");

    private final SysUserMapper userMapper;
    private final VolunteerProfileMapper profileMapper;
    private final AuthRefreshTokenMapper refreshTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final CryptoService crypto;
    private final AppProperties props;
    private final Clock clock;
    private final ZoneId zone;
    private final AuditService auditService;
    private final String dummyHash;

    public AuthService(SysUserMapper userMapper, VolunteerProfileMapper profileMapper,
                       AuthRefreshTokenMapper refreshTokenMapper, PasswordEncoder passwordEncoder,
                       JwtService jwtService, CryptoService crypto, AppProperties props, Clock clock,
                       ZoneId zone, AuditService auditService) {
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.crypto = crypto;
        this.props = props;
        this.clock = clock;
        this.zone = zone;
        this.auditService = auditService;
        this.dummyHash = passwordEncoder.encode("timing-equalizer-not-a-real-password");
    }

    public static void validatePassword(String password, String username) {
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "密码长度需为 8–64 位");
        }
        String lower = password.toLowerCase();
        if (!lower.matches(".*[a-z].*") || !lower.matches(".*[0-9].*")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, null, "密码需同时包含字母和数字");
        }
        if (WEAK_PASSWORDS.contains(lower) || lower.contains(username.toLowerCase())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "密码过于简单或包含用户名，请更换");
        }
    }

    @Transactional
    public RegisterResult register(RegisterRequest req) {
        String username = req.username().trim();
        String displayName = req.displayName().trim();
        validatePassword(req.password(), username);
        String mobile = req.mobile() == null || req.mobile().isBlank() ? null : CryptoService.normalizeMobile(req.mobile());
        if (mobile != null && !MOBILE.matcher(mobile).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "手机号格式不正确");
        }
        if (userMapper.selectIdByUsername(username) != null) {
            throw new BusinessException(ErrorCode.VALIDATION_CONFLICT, "用户名已被使用");
        }
        String mobileHash = mobile == null ? null : crypto.blindIndex(mobile);
        if (mobileHash != null && profileMapper.selectByMobileHash(mobileHash) != null) {
            throw new BusinessException(ErrorCode.VALIDATION_CONFLICT, "手机号已注册");
        }
        Instant now = Instant.now(clock);
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setDisplayName(displayName);
        user.setStatus("ACTIVE");
        user.setFailedLoginCount(0);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        user.setPasswordChangedAt(now);
        userMapper.insert(user);

        Long roleId = userMapper.selectRoleIdByCode("VOLUNTEER");
        if (roleId == null) throw new IllegalStateException("VOLUNTEER role missing; run schema.sql");
        userMapper.insertUserRole(user.getId(), roleId);

        String realName = req.realName() == null || req.realName().isBlank() ? displayName : req.realName().trim();
        VolunteerProfile profile = new VolunteerProfile();
        profile.setUserId(user.getId());
        profile.setVolunteerNo(Ids.businessNo("V", LocalDate.now(clock.withZone(zone))));
        profile.setRealNameEnc(crypto.encrypt(realName, "profile.realName"));
        if (mobile != null) {
            profile.setMobileEnc(crypto.encrypt(mobile, "profile.mobile"));
            profile.setMobileHash(mobileHash);
            profile.setMobileLast4(mobile.substring(mobile.length() - 4));
        }
        profile.setStatus("PENDING");
        profile.setTotalMinutes(0L);
        profile.setCreatedAt(now);
        profile.setUpdatedAt(now);
        profileMapper.insert(profile);

        auditService.success(user.getId(), "USER_REGISTER", "user", String.valueOf(user.getId()), null, null);
        return new RegisterResult(buildUserView(user, List.of("VOLUNTEER")));
    }

    @Transactional
    public AuthToken login(LoginRequest req) {
        String account = req.account().trim();
        SysUser user = null;
        if (MOBILE.matcher(account).matches()) {
            VolunteerProfile p = profileMapper.selectByMobileHash(crypto.blindIndex(account));
            if (p != null) user = userMapper.selectById(p.getUserId());
        }
        if (user == null) {
            user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, account));
        }
        Instant now = Instant.now(clock);
        if (user == null) {
            passwordEncoder.matches(req.password(), dummyHash);
            throw new BusinessException(ErrorCode.AUTH_BAD_CREDENTIALS);
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new BusinessException(ErrorCode.AUTH_ACCOUNT_LOCKED);
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED);
        }
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            int failures = (user.getFailedLoginCount() == null ? 0 : user.getFailedLoginCount()) + 1;
            int max = props.getSecurity().getLoginMaxFailures();
            if (failures >= max) {
                user.setFailedLoginCount(0);
                user.setLockedUntil(now.plus(props.getSecurity().getLoginLockDuration()));
            } else {
                user.setFailedLoginCount(failures);
            }
            user.setUpdatedAt(now);
            userMapper.updateById(user);
            auditService.failure(user.getId(), "USER_LOGIN", "user", String.valueOf(user.getId()), "bad credentials");
            throw new BusinessException(ErrorCode.AUTH_BAD_CREDENTIALS);
        }
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        user.setUpdatedAt(now);
        userMapper.updateById(user);
        List<String> roles = userMapper.selectRoleCodes(user.getId());
        return issueTokens(user, roles, null);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AuthToken refresh(String rawToken) {
        String hash = CryptoService.sha256Hex(rawToken);
        AuthRefreshToken existing = refreshTokenMapper.selectOne(
                new LambdaQueryWrapper<AuthRefreshToken>().eq(AuthRefreshToken::getTokenHash, hash));
        Instant now = Instant.now(clock);
        if (existing == null) throw new BusinessException(ErrorCode.AUTH_REFRESH_INVALID);
        if (!"ACTIVE".equals(existing.getStatus())) {
            revokeFamily(existing.getFamilyId(), now);
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }
        if (existing.getExpiresAt() == null || existing.getExpiresAt().isBefore(now)) {
            existing.setStatus("REVOKED");
            refreshTokenMapper.updateById(existing);
            throw new BusinessException(ErrorCode.AUTH_TOKEN_EXPIRED);
        }
        SysUser user = userMapper.selectById(existing.getUserId());
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.AUTH_ACCOUNT_DISABLED);
        }
        List<String> roles = userMapper.selectRoleCodes(user.getId());
        IssuedRefresh next = newRefreshToken(user.getId(), existing.getFamilyId(), now, existing.getDeviceLabel(), existing.getIpHash());

        int updated = refreshTokenMapper.update(null, new LambdaUpdateWrapper<AuthRefreshToken>()
                .eq(AuthRefreshToken::getId, existing.getId())
                .eq(AuthRefreshToken::getStatus, "ACTIVE")
                .set(AuthRefreshToken::getStatus, "ROTATED")
                .set(AuthRefreshToken::getRotatedAt, now)
                .set(AuthRefreshToken::getReplacedByTokenId, next.entity().getId()));
        if (updated != 1) {
            revokeFamily(existing.getFamilyId(), now);
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }
        return buildAuthToken(user, roles, next);
    }

    @Transactional
    public void logout(Long userId, String rawRefreshToken) {
        Instant now = Instant.now(clock);
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            AuthRefreshToken existing = refreshTokenMapper.selectOne(
                    new LambdaQueryWrapper<AuthRefreshToken>().eq(AuthRefreshToken::getTokenHash, CryptoService.sha256Hex(rawRefreshToken)));
            if (existing != null && (userId == null || existing.getUserId().equals(userId))) {
                revokeFamily(existing.getFamilyId(), now);
            }
        } else if (userId != null) {
            refreshTokenMapper.update(null, new LambdaUpdateWrapper<AuthRefreshToken>()
                    .eq(AuthRefreshToken::getUserId, userId).eq(AuthRefreshToken::getStatus, "ACTIVE")
                    .set(AuthRefreshToken::getStatus, "REVOKED"));
        }
    }

    private void revokeFamily(String familyId, Instant now) {
        refreshTokenMapper.update(null, new LambdaUpdateWrapper<AuthRefreshToken>()
                .eq(AuthRefreshToken::getFamilyId, familyId).eq(AuthRefreshToken::getStatus, "ACTIVE")
                .set(AuthRefreshToken::getStatus, "REVOKED"));
        // also mark rotated-but-replayed tokens as revoked for clarity
        refreshTokenMapper.update(null, new LambdaUpdateWrapper<AuthRefreshToken>()
                .eq(AuthRefreshToken::getFamilyId, familyId).eq(AuthRefreshToken::getStatus, "ROTATED")
                .set(AuthRefreshToken::getStatus, "REVOKED"));
    }

    private record IssuedRefresh(AuthRefreshToken entity, String raw) {}

    private IssuedRefresh newRefreshToken(Long userId, String familyId, Instant now, String deviceLabel, String ipHash) {
        String raw = Ids.secureToken(32);
        AuthRefreshToken token = new AuthRefreshToken();
        token.setUserId(userId);
        token.setFamilyId(familyId);
        token.setTokenHash(CryptoService.sha256Hex(raw));
        token.setStatus("ACTIVE");
        token.setIssuedAt(now);
        token.setExpiresAt(now.plus(props.getSecurity().getRefreshTokenTtl()));
        token.setDeviceLabel(deviceLabel);
        token.setIpHash(ipHash);
        token.setCreatedAt(now);
        refreshTokenMapper.insert(token);
        return new IssuedRefresh(token, raw);
    }

    private AuthToken issueTokens(SysUser user, List<String> roles, String deviceLabel) {
        Instant now = Instant.now(clock);
        IssuedRefresh refresh = newRefreshToken(user.getId(), UUID.randomUUID().toString(), now, deviceLabel, null);
        return buildAuthToken(user, roles, refresh);
    }

    private AuthToken buildAuthToken(SysUser user, List<String> roles, IssuedRefresh refresh) {
        AuthPrincipal principal = new AuthPrincipal(user.getId(), user.getUsername(), user.getDisplayName(), roles);
        String access = jwtService.issue(principal);
        return new AuthToken(access, "Bearer", jwtService.accessTokenTtlSeconds(), refresh.raw(), buildUserView(user, roles));
    }

    public UserView me(long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        return buildUserView(user, userMapper.selectRoleCodes(userId));
    }

    public UserView buildUserView(SysUser user, List<String> roles) {
        VolunteerProfile p = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, user.getId()));
        ProfileView pv = null;
        if (p != null) {
            String realName = null;
            try {
                realName = crypto.decrypt(p.getRealNameEnc(), "profile.realName");
            } catch (Exception ignored) {
            }
            pv = new ProfileView(String.valueOf(p.getId()), p.getVolunteerNo(), realName,
                    CryptoService.maskMobile(p.getMobileLast4()), p.getSkills(), p.getServiceArea(), p.getStatus(),
                    p.getTotalMinutes() == null ? 0 : p.getTotalMinutes(), p.getVerifiedAt() == null ? null : p.getVerifiedAt().toString());
        }
        return new UserView(String.valueOf(user.getId()), user.getUsername(), user.getDisplayName(), roles, pv);
    }

    @Transactional
    public UserView updateMe(long userId, UpdateMeRequest req) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        user.setDisplayName(req.displayName().trim());
        user.setUpdatedAt(Instant.now(clock));
        userMapper.updateById(user);
        return me(userId);
    }

    /** Non-locking profile check for the current user (must be an ACTIVE volunteer profile). */
    public VolunteerProfile requireActiveProfile(long userId) {
        VolunteerProfile p = profileMapper.selectOne(new LambdaQueryWrapper<VolunteerProfile>().eq(VolunteerProfile::getUserId, userId));
        if (p == null) throw new BusinessException(ErrorCode.PROFILE_NOT_FOUND);
        if (!"ACTIVE".equals(p.getStatus())) throw new BusinessException(ErrorCode.PROFILE_NOT_ACTIVE);
        return p;
    }

    @Scheduled(cron = "0 40 3 * * *", zone = "Asia/Shanghai")
    public void cleanupExpiredTokens() {
        Instant now = Instant.now(clock);
        refreshTokenMapper.delete(new LambdaQueryWrapper<AuthRefreshToken>().lt(AuthRefreshToken::getExpiresAt, now.minusSeconds(86400L * 30)));
    }
}
