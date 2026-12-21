package com.yiqilai.volunteer.config;

import com.yiqilai.volunteer.common.CryptoService;
import com.yiqilai.volunteer.common.Ids;
import com.yiqilai.volunteer.entity.CommunityActivity;
import com.yiqilai.volunteer.entity.SysUser;
import com.yiqilai.volunteer.entity.VolunteerProfile;
import com.yiqilai.volunteer.mapper.CommunityActivityMapper;
import com.yiqilai.volunteer.mapper.SysUserMapper;
import com.yiqilai.volunteer.mapper.VolunteerProfileMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;

/**
 * 仅供本地演示/验收：仅当 DEMO_SEED=true 且提供 DEMO_SEED_PASSWORD 时创建演示账号与活动；仓库不保存任何默认口令。
 * 幂等：已存在 admin 账号时直接跳过。
 */
@Component
@ConditionalOnProperty(prefix = "app.dev", name = "demo-seed", havingValue = "true")
public class DevDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);

    private final SysUserMapper userMapper;
    private final VolunteerProfileMapper profileMapper;
    private final CommunityActivityMapper activityMapper;
    private final PasswordEncoder passwordEncoder;
    private final CryptoService crypto;
    private final AppProperties props;
    private final Clock clock;

    public DevDataSeeder(SysUserMapper userMapper, VolunteerProfileMapper profileMapper, CommunityActivityMapper activityMapper,
                         PasswordEncoder passwordEncoder, CryptoService crypto, AppProperties props, Clock clock) {
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.activityMapper = activityMapper;
        this.passwordEncoder = passwordEncoder;
        this.crypto = crypto;
        this.props = props;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String password = props.getDev().getSeedPassword();
        if (password == null || password.isBlank()) {
            log.warn("DEMO_SEED=true 但未提供 DEMO_SEED_PASSWORD，跳过演示数据初始化");
            return;
        }
        if (userMapper.selectIdByUsername("admin") != null) {
            log.info("Demo data already present, skip seeding");
            return;
        }
        Instant now = clock.instant();
        ZoneId zone = ZoneId.of(props.getTimeZone());

        Long adminId = createUser("admin", "系统管理员", password, List.of("ADMIN"));
        Long organizerId = createUser("organizer", "社区组织者", password, List.of("ORGANIZER"));
        Long volunteerUserId = createUser("volunteer", "林晓", password, List.of("VOLUNTEER"));
        createProfile(volunteerUserId, "林晓", "13800138000", "ACTIVE", "活动引导、摄影", "东湖社区", now);

        // 1) 草稿活动
        seedActivity(organizerId, "DRAFT", "冬季社区读书分享会（筹备中）", "阅读分享", "东湖社区图书室",
                now.plus(10, java.time.temporal.ChronoUnit.DAYS), 16, now, zone, false);
        // 2) 可报名的未来活动
        seedActivity(organizerId, "PUBLISHED", "周末社区图书整理志愿活动", "文化服务", "东湖社区图书室",
                now.plus(3, java.time.temporal.ChronoUnit.DAYS), 12, now, zone, false);
        // 3) 现在正处于签到与签退窗口内的活动（用于走通签到/签退/时长/证明流程）
        seedActivity(organizerId, "PUBLISHED", "社区环境清洁行动（进行中）", "环境环保", "东湖社区中心广场",
                now.plus(2, java.time.temporal.ChronoUnit.HOURS), 20, now, zone, true);
        // 4) 已结束活动
        seedActivity(organizerId, "FINISHED", "社区助老陪伴活动（已结束）", "为老服务", "东湖社区养老服务站",
                now.minus(5, java.time.temporal.ChronoUnit.DAYS), 10, now, zone, false);
        log.info("Demo data seeded: accounts admin / organizer / volunteer (password from DEMO_SEED_PASSWORD)");
    }

    private Long createUser(String username, String displayName, String password, List<String> roles) {
        Instant now = clock.instant();
        SysUser u = new SysUser();
        u.setUsername(username);
        u.setPasswordHash(passwordEncoder.encode(password));
        u.setDisplayName(displayName);
        u.setStatus("ACTIVE");
        u.setFailedLoginCount(0);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        u.setPasswordChangedAt(now);
        userMapper.insert(u);
        for (String code : roles) {
            Long roleId = userMapper.selectRoleIdByCode(code);
            if (roleId == null) throw new IllegalStateException("Role missing: " + code + "; run docs/build/schema.sql");
            userMapper.insertUserRole(u.getId(), roleId);
        }
        return u.getId();
    }

    private void createProfile(Long userId, String realName, String mobile, String status, String skills, String area, Instant now) {
        String normalized = CryptoService.normalizeMobile(mobile);
        VolunteerProfile p = new VolunteerProfile();
        p.setUserId(userId);
        p.setVolunteerNo(Ids.businessNo("V", LocalDate.now(clock.withZone(ZoneId.of(props.getTimeZone())))));
        p.setRealNameEnc(crypto.encrypt(realName, "profile.realName"));
        p.setMobileEnc(crypto.encrypt(normalized, "profile.mobile"));
        p.setMobileHash(crypto.blindIndex(normalized));
        p.setMobileLast4(normalized.substring(normalized.length() - 4));
        p.setSkills(skills);
        p.setServiceArea(area);
        p.setStatus(status);
        p.setTotalMinutes(0L);
        p.setVerifiedAt(now);
        p.setCreatedAt(now);
        p.setUpdatedAt(now);
        profileMapper.insert(p);
    }

    private void seedActivity(Long organizerId, String status, String title, String category, String location,
                              Instant anchor, int capacity, Instant now, ZoneId zone, boolean ongoingNow) {
        Instant regStart;
        Instant regEnd;
        Instant start;
        Instant end;
        Instant checkinOpen;
        Instant checkinClose;
        Instant checkoutOpen;
        Instant checkoutClose;
        if (ongoingNow) {
            // 正在进行：now 落在签到窗与签退窗内
            start = now.minusSeconds(600);
            end = now.plusSeconds(7200);
            regStart = now.minusSeconds(3 * 86400L);
            regEnd = now.minusSeconds(3600);
            checkinOpen = now.minusSeconds(1800);
            checkinClose = now.plusSeconds(1800);
            checkoutOpen = now.minusSeconds(300);
            checkoutClose = now.plusSeconds(9000);
            // 关系：checkin_close<=checkout_open 必须成立，因此把 checkin_close 调到 checkout_open 之前
            checkinClose = now.minusSeconds(300);
        } else if ("FINISHED".equals(status)) {
            start = anchor;
            end = anchor.plusSeconds(7200);
            regStart = anchor.minusSeconds(5 * 86400L);
            regEnd = anchor.minusSeconds(86400);
            checkinOpen = start.minusSeconds(1800);
            checkinClose = start.plusSeconds(600);
            checkoutOpen = checkinClose;
            checkoutClose = end.plusSeconds(1800);
        } else {
            start = anchor;
            end = anchor.plusSeconds(7200);
            regStart = now.minusSeconds(86400);
            regEnd = start.minusSeconds(3600);
            checkinOpen = start.minusSeconds(1800);
            checkinClose = start.plusSeconds(600);
            checkoutOpen = checkinClose;
            checkoutClose = end.plusSeconds(1800);
        }
        CommunityActivity a = new CommunityActivity();
        a.setActivityNo(Ids.businessNo("A", LocalDate.ofInstant(now, zone)));
        a.setTitle(title);
        a.setDescription(title + "。欢迎热心志愿者参与，请按时到场并完成签到、签退。");
        a.setCategory(category);
        a.setOrganizerId(organizerId);
        a.setLocation(location);
        LocalDate serviceDate = LocalDate.ofInstant(start, zone);
        a.setServiceDate(serviceDate);
        a.setRegistrationStartAt(regStart);
        a.setRegistrationEndAt(regEnd);
        a.setStartAt(start);
        a.setEndAt(end);
        a.setCheckinOpenAt(checkinOpen);
        a.setCheckinCloseAt(checkinClose);
        a.setCheckoutOpenAt(checkoutOpen);
        a.setCheckoutCloseAt(checkoutClose);
        a.setCapacity(capacity);
        a.setBookedCount(0);
        a.setStatus(status);
        if ("PUBLISHED".equals(status)) a.setPublishedAt(now);
        if ("FINISHED".equals(status)) { a.setPublishedAt(regStart); a.setFinishedAt(now); }
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        activityMapper.insert(a);
    }
}
