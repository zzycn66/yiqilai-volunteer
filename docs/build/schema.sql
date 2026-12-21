-- 益起来 · 社区志愿服务管理助手
-- Target: MySQL 8.4+ (CHECK constraints and functional/generated columns are enforced)
SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE DATABASE IF NOT EXISTS yiqilai_volunteer
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE yiqilai_volunteer;

-- =========================================================
-- 1. Accounts, roles, authentication, volunteer profile
-- =========================================================
CREATE TABLE sys_user (
  id BIGINT NOT NULL AUTO_INCREMENT,
  username VARCHAR(64) NOT NULL COMMENT '登录名，大小写不敏感由排序规则决定',
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 哈希',
  display_name VARCHAR(64) NOT NULL,
  email VARCHAR(128) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  failed_login_count INT NOT NULL DEFAULT 0,
  locked_until DATETIME(3) NULL,
  last_login_at DATETIME(3) NULL,
  password_changed_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_username (username),
  CONSTRAINT chk_user_status CHECK (status IN ('ACTIVE', 'DISABLED')),
  CONSTRAINT chk_user_failed_login CHECK (failed_login_count >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统账号';

CREATE TABLE sys_role (
  id BIGINT NOT NULL AUTO_INCREMENT,
  code VARCHAR(32) NOT NULL,
  name VARCHAR(64) NOT NULL,
  description VARCHAR(255) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_role_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色字典';

CREATE TABLE sys_user_role (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_id, role_id),
  KEY idx_user_role_role (role_id),
  CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT fk_user_role_role FOREIGN KEY (role_id) REFERENCES sys_role (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户角色关联';

CREATE TABLE auth_refresh_token (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  family_id CHAR(36) NOT NULL COMMENT '一次登录令牌族 UUID',
  token_hash CHAR(64) NOT NULL COMMENT '刷新令牌 SHA-256 十六进制哈希',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  issued_at DATETIME(3) NOT NULL,
  expires_at DATETIME(3) NOT NULL,
  rotated_at DATETIME(3) NULL,
  replaced_by_token_id BIGINT NULL,
  device_label VARCHAR(64) NULL,
  ip_hash CHAR(64) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_refresh_token_hash (token_hash),
  KEY idx_refresh_user_family (user_id, family_id, status),
  KEY idx_refresh_expires (expires_at),
  CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT chk_refresh_status CHECK (status IN ('ACTIVE', 'ROTATED', 'REVOKED')),
  CONSTRAINT chk_refresh_time CHECK (expires_at > issued_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='刷新令牌（仅哈希）';

CREATE TABLE volunteer_profile (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  volunteer_no VARCHAR(32) NOT NULL,
  real_name_enc VARBINARY(1024) NULL COMMENT 'AES-256-GCM 密文，核验时必填',
  mobile_enc VARBINARY(512) NULL COMMENT 'AES-256-GCM 密文',
  mobile_hash CHAR(64) NULL COMMENT 'HMAC-SHA-256 盲索引，仅精确匹配',
  mobile_last4 CHAR(4) NULL,
  emergency_contact_enc VARBINARY(1024) NULL,
  skills VARCHAR(500) NULL,
  service_area VARCHAR(128) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  total_minutes BIGINT NOT NULL DEFAULT 0 COMMENT '有效时长汇总缓存，唯一写入口为记账服务',
  verified_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_profile_user (user_id),
  UNIQUE KEY uk_profile_no (volunteer_no),
  KEY idx_profile_mobile_hash (mobile_hash),
  KEY idx_profile_status (status),
  CONSTRAINT fk_profile_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT chk_profile_status CHECK (status IN ('PENDING', 'ACTIVE', 'SUSPENDED')),
  CONSTRAINT chk_profile_total_nonnegative CHECK (total_minutes >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='志愿者档案与时长汇总';

-- =========================================================
-- 2. Activities, registrations, attendance, service ledger
-- =========================================================
CREATE TABLE community_activity (
  id BIGINT NOT NULL AUTO_INCREMENT,
  activity_no VARCHAR(32) NOT NULL,
  title VARCHAR(128) NOT NULL,
  cover_url VARCHAR(512) NULL,
  description TEXT NOT NULL,
  category VARCHAR(32) NOT NULL,
  organizer_id BIGINT NOT NULL COMMENT '创建/负责的组织者 sys_user.id',
  location VARCHAR(255) NOT NULL,
  service_date DATE NOT NULL COMMENT '业务日期 Asia/Shanghai',
  registration_start_at DATETIME(3) NOT NULL,
  registration_end_at DATETIME(3) NOT NULL,
  start_at DATETIME(3) NOT NULL,
  end_at DATETIME(3) NOT NULL,
  checkin_open_at DATETIME(3) NOT NULL,
  checkin_close_at DATETIME(3) NOT NULL,
  checkout_open_at DATETIME(3) NOT NULL,
  checkout_close_at DATETIME(3) NOT NULL,
  capacity INT NOT NULL,
  booked_count INT NOT NULL DEFAULT 0 COMMENT 'CONFIRMED 报名数缓存',
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
  cancel_reason VARCHAR(500) NULL,
  published_at DATETIME(3) NULL,
  cancelled_at DATETIME(3) NULL,
  finished_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_activity_no (activity_no),
  KEY idx_activity_discover (status, registration_start_at, registration_end_at, start_at),
  KEY idx_activity_organizer (organizer_id, created_at),
  KEY idx_activity_checkout_close (status, checkout_close_at),
  KEY idx_activity_start (status, start_at),
  CONSTRAINT fk_activity_organizer FOREIGN KEY (organizer_id) REFERENCES sys_user (id),
  CONSTRAINT chk_activity_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'CANCELLED', 'FINISHED')),
  CONSTRAINT chk_activity_capacity CHECK (capacity >= 1),
  CONSTRAINT chk_activity_booked CHECK (booked_count >= 0 AND booked_count <= capacity),
  CONSTRAINT chk_activity_time CHECK (
    registration_start_at <= registration_end_at
    AND registration_end_at <= start_at
    AND start_at < end_at
    AND checkin_open_at <= start_at
    AND start_at <= checkin_close_at
    AND checkin_close_at <= checkout_open_at
    AND checkout_open_at <= end_at
    AND end_at <= checkout_close_at
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='志愿活动';

CREATE TABLE registration (
  id BIGINT NOT NULL AUTO_INCREMENT,
  registration_no VARCHAR(32) NOT NULL,
  activity_id BIGINT NOT NULL,
  volunteer_id BIGINT NOT NULL COMMENT 'volunteer_profile.id',
  status VARCHAR(24) NOT NULL DEFAULT 'CONFIRMED',
  source VARCHAR(16) NOT NULL DEFAULT 'WEB',
  idempotency_key VARCHAR(64) NULL COMMENT 'Web 请求幂等键；AI 来源由服务端写入 actionKey',
  registered_at DATETIME(3) NOT NULL,
  cancelled_at DATETIME(3) NULL,
  cancel_reason VARCHAR(255) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_registration_no (registration_no),
  UNIQUE KEY uk_reg_activity_volunteer (activity_id, volunteer_id),
  UNIQUE KEY uk_reg_volunteer_idem (volunteer_id, idempotency_key),
  KEY idx_reg_volunteer (volunteer_id, status, registered_at),
  KEY idx_reg_activity_status (activity_id, status),
  CONSTRAINT fk_reg_activity FOREIGN KEY (activity_id) REFERENCES community_activity (id),
  CONSTRAINT fk_reg_volunteer FOREIGN KEY (volunteer_id) REFERENCES volunteer_profile (id),
  CONSTRAINT chk_reg_status CHECK (status IN ('CONFIRMED', 'CANCELLED', 'CANCELLED_BY_ACTIVITY')),
  CONSTRAINT chk_reg_source CHECK (source IN ('WEB', 'AI'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='活动报名';

CREATE TABLE attendance_record (
  id BIGINT NOT NULL AUTO_INCREMENT,
  registration_id BIGINT NOT NULL,
  activity_id BIGINT NOT NULL,
  volunteer_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL,
  check_in_at DATETIME(3) NOT NULL,
  check_out_at DATETIME(3) NULL,
  checkin_source VARCHAR(16) NOT NULL DEFAULT 'WEB',
  checkout_source VARCHAR(16) NULL,
  effective_minutes INT NOT NULL DEFAULT 0,
  exception_code VARCHAR(32) NULL,
  exception_note VARCHAR(500) NULL,
  verified_by BIGINT NULL,
  verified_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_attendance_registration (registration_id),
  KEY idx_attendance_activity_status (activity_id, status),
  KEY idx_attendance_volunteer_status (volunteer_id, status),
  KEY idx_attendance_activity_volunteer (activity_id, volunteer_id),
  CONSTRAINT fk_attendance_registration FOREIGN KEY (registration_id) REFERENCES registration (id),
  CONSTRAINT fk_attendance_activity FOREIGN KEY (activity_id) REFERENCES community_activity (id),
  CONSTRAINT fk_attendance_volunteer FOREIGN KEY (volunteer_id) REFERENCES volunteer_profile (id),
  CONSTRAINT fk_attendance_verifier FOREIGN KEY (verified_by) REFERENCES sys_user (id),
  CONSTRAINT chk_attendance_status CHECK (status IN ('CHECKED_IN', 'COMPLETED', 'EXCEPTION', 'VOIDED')),
  CONSTRAINT chk_attendance_checkin_source CHECK (checkin_source IN ('WEB', 'AI', 'ADMIN')),
  CONSTRAINT chk_attendance_checkout_source CHECK (checkout_source IS NULL OR checkout_source IN ('WEB', 'AI', 'ADMIN')),
  CONSTRAINT chk_attendance_minutes CHECK (
    effective_minutes >= 0
    AND (status <> 'COMPLETED' OR effective_minutes > 0)
    AND (status = 'COMPLETED' OR effective_minutes = 0)
  ),
  CONSTRAINT chk_attendance_checkout_time CHECK (check_out_at IS NULL OR check_out_at >= check_in_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='出勤记录';

CREATE TABLE service_record (
  id BIGINT NOT NULL AUTO_INCREMENT,
  attendance_id BIGINT NOT NULL,
  activity_id BIGINT NOT NULL,
  volunteer_id BIGINT NOT NULL,
  activity_title_snapshot VARCHAR(128) NOT NULL,
  service_date DATE NOT NULL,
  effective_minutes INT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  first_completed_at DATETIME(3) NOT NULL,
  last_adjusted_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_service_attendance (attendance_id),
  KEY idx_service_volunteer_date (volunteer_id, status, service_date),
  KEY idx_service_activity (activity_id, status),
  CONSTRAINT fk_service_attendance FOREIGN KEY (attendance_id) REFERENCES attendance_record (id),
  CONSTRAINT fk_service_activity FOREIGN KEY (activity_id) REFERENCES community_activity (id),
  CONSTRAINT fk_service_volunteer FOREIGN KEY (volunteer_id) REFERENCES volunteer_profile (id),
  CONSTRAINT chk_service_status CHECK (status IN ('ACTIVE', 'VOIDED')),
  CONSTRAINT chk_service_minutes CHECK (
    (status = 'ACTIVE' AND effective_minutes > 0)
    OR (status = 'VOIDED' AND effective_minutes = 0)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='服务记录（当前有效投影）';

CREATE TABLE attendance_correction (
  id BIGINT NOT NULL AUTO_INCREMENT,
  attendance_id BIGINT NOT NULL,
  volunteer_id BIGINT NOT NULL,
  before_status VARCHAR(16) NOT NULL,
  after_status VARCHAR(16) NOT NULL,
  before_minutes INT NOT NULL,
  after_minutes INT NOT NULL,
  minutes_delta INT NOT NULL,
  reason VARCHAR(500) NOT NULL,
  evidence_url VARCHAR(512) NULL,
  before_json JSON NOT NULL,
  after_json JSON NOT NULL,
  operator_id BIGINT NOT NULL,
  request_id VARCHAR(64) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_correction_request (request_id),
  KEY idx_correction_attendance (attendance_id, created_at),
  KEY idx_correction_volunteer (volunteer_id, created_at),
  CONSTRAINT fk_correction_attendance FOREIGN KEY (attendance_id) REFERENCES attendance_record (id),
  CONSTRAINT fk_correction_volunteer FOREIGN KEY (volunteer_id) REFERENCES volunteer_profile (id),
  CONSTRAINT fk_correction_operator FOREIGN KEY (operator_id) REFERENCES sys_user (id),
  CONSTRAINT chk_correction_before_status CHECK (before_status IN ('EXCEPTION', 'COMPLETED', 'VOIDED')),
  CONSTRAINT chk_correction_after_status CHECK (after_status IN ('COMPLETED', 'VOIDED')),
  CONSTRAINT chk_correction_minutes CHECK (
    before_minutes >= 0
    AND after_minutes >= 0
    AND minutes_delta = after_minutes - before_minutes
    AND (after_status = 'COMPLETED' OR after_minutes = 0)
    AND (after_status <> 'COMPLETED' OR after_minutes > 0)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='出勤补录、更正与作废';

CREATE TABLE service_minutes_ledger (
  id BIGINT NOT NULL AUTO_INCREMENT,
  volunteer_id BIGINT NOT NULL,
  service_record_id BIGINT NOT NULL,
  attendance_id BIGINT NOT NULL,
  correction_id BIGINT NULL,
  entry_type VARCHAR(16) NOT NULL,
  minutes_delta INT NOT NULL,
  balance_after BIGINT NOT NULL,
  service_date DATE NOT NULL,
  biz_key VARCHAR(96) NOT NULL,
  occurred_at DATETIME(3) NOT NULL,
  created_by BIGINT NULL COMMENT 'NULL 表示系统结算',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_ledger_biz_key (biz_key),
  KEY idx_ledger_volunteer_date (volunteer_id, service_date, id),
  KEY idx_ledger_service_record (service_record_id),
  KEY idx_ledger_attendance (attendance_id),
  KEY idx_ledger_correction (correction_id),
  CONSTRAINT fk_ledger_volunteer FOREIGN KEY (volunteer_id) REFERENCES volunteer_profile (id),
  CONSTRAINT fk_ledger_service FOREIGN KEY (service_record_id) REFERENCES service_record (id),
  CONSTRAINT fk_ledger_attendance FOREIGN KEY (attendance_id) REFERENCES attendance_record (id),
  CONSTRAINT fk_ledger_correction FOREIGN KEY (correction_id) REFERENCES attendance_correction (id),
  CONSTRAINT fk_ledger_creator FOREIGN KEY (created_by) REFERENCES sys_user (id),
  CONSTRAINT chk_ledger_type CHECK (entry_type IN ('EARN', 'ADJUST', 'REVERSE')),
  CONSTRAINT chk_ledger_amount CHECK (
    minutes_delta <> 0
    AND (
      (entry_type = 'EARN' AND minutes_delta > 0)
      OR (entry_type = 'REVERSE' AND minutes_delta < 0)
      OR (entry_type = 'ADJUST')
    )
  ),
  CONSTRAINT chk_ledger_balance CHECK (balance_after >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='有效时长只追加账本';

-- =========================================================
-- 3. Certificate applications and audit log
-- =========================================================
CREATE TABLE certificate_application (
  id BIGINT NOT NULL AUTO_INCREMENT,
  application_no VARCHAR(32) NOT NULL,
  volunteer_id BIGINT NOT NULL,
  period_start DATE NOT NULL,
  period_end DATE NOT NULL,
  purpose VARCHAR(255) NOT NULL,
  total_minutes INT NOT NULL,
  service_count INT NOT NULL,
  snapshot_json JSON NOT NULL,
  snapshot_hash CHAR(64) NOT NULL,
  idempotency_key VARCHAR(64) NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING_REVIEW',
  verification_code VARCHAR(64) NULL,
  pending_guard TINYINT GENERATED ALWAYS AS
    (CASE WHEN status = 'PENDING_REVIEW' THEN 1 ELSE NULL END) STORED,
  reviewer_id BIGINT NULL,
  review_comment VARCHAR(500) NULL,
  reviewed_at DATETIME(3) NULL,
  issued_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_cert_application_no (application_no),
  UNIQUE KEY uk_cert_verification_code (verification_code),
  UNIQUE KEY uk_cert_pending_guard (volunteer_id, pending_guard),
  UNIQUE KEY uk_cert_volunteer_idem (volunteer_id, idempotency_key),
  KEY idx_cert_volunteer (volunteer_id, status, created_at),
  KEY idx_cert_review_queue (status, created_at),
  CONSTRAINT fk_cert_volunteer FOREIGN KEY (volunteer_id) REFERENCES volunteer_profile (id),
  CONSTRAINT fk_cert_reviewer FOREIGN KEY (reviewer_id) REFERENCES sys_user (id),
  CONSTRAINT chk_cert_status CHECK (status IN ('PENDING_REVIEW', 'ISSUED', 'REJECTED', 'WITHDRAWN', 'STALE')),
  CONSTRAINT chk_cert_period CHECK (period_start <= period_end),
  CONSTRAINT chk_cert_total CHECK (total_minutes > 0 AND service_count >= 0),
  CONSTRAINT chk_cert_issued CHECK (
    status <> 'ISSUED' OR (issued_at IS NOT NULL AND verification_code IS NOT NULL)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='时长证明申请与冻结快照';

CREATE TABLE audit_log (
  id BIGINT NOT NULL AUTO_INCREMENT,
  actor_user_id BIGINT NULL,
  actor_role VARCHAR(32) NULL,
  action VARCHAR(64) NOT NULL,
  resource_type VARCHAR(64) NOT NULL,
  resource_id VARCHAR(64) NULL,
  result VARCHAR(16) NOT NULL DEFAULT 'SUCCESS',
  request_id VARCHAR(64) NULL,
  trace_id VARCHAR(64) NULL,
  ip_hash CHAR(64) NULL,
  user_agent_hash CHAR(64) NULL,
  before_json JSON NULL,
  after_json JSON NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_audit_actor_time (actor_user_id, created_at),
  KEY idx_audit_resource (resource_type, resource_id, created_at),
  KEY idx_audit_action_time (action, created_at),
  KEY idx_audit_request (request_id),
  CONSTRAINT chk_audit_result CHECK (result IN ('SUCCESS', 'FAILURE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='不可变审计（仅追加）';

-- =========================================================
-- 4. AI chat, pending actions, tool invocation audit
-- =========================================================
CREATE TABLE ai_chat_session (
  id BIGINT NOT NULL AUTO_INCREMENT,
  session_key CHAR(36) NOT NULL,
  user_id BIGINT NOT NULL,
  title VARCHAR(100) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  last_active_at DATETIME(3) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_chat_session_key (session_key),
  KEY idx_chat_session_user_active (user_id, status, last_active_at),
  CONSTRAINT fk_chat_session_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT chk_chat_session_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 会话';

CREATE TABLE ai_pending_action (
  id BIGINT NOT NULL AUTO_INCREMENT,
  action_key CHAR(36) NOT NULL,
  session_id BIGINT NULL,
  user_id BIGINT NOT NULL,
  tool_name VARCHAR(64) NOT NULL,
  intent_hash CHAR(64) NOT NULL,
  args_json JSON NOT NULL,
  summary VARCHAR(1000) NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
  idempotency_key VARCHAR(64) NOT NULL,
  expires_at DATETIME(3) NOT NULL,
  confirmed_at DATETIME(3) NULL,
  result_resource_type VARCHAR(64) NULL,
  result_resource_id VARCHAR(64) NULL,
  result_json JSON NULL,
  error_code VARCHAR(64) NULL,
  error_message VARCHAR(500) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_pending_action_key (action_key),
  UNIQUE KEY uk_pending_idempotency (idempotency_key),
  KEY idx_pending_user_status (user_id, status, expires_at),
  KEY idx_pending_intent (user_id, tool_name, intent_hash, status),
  KEY idx_pending_expire (status, expires_at),
  KEY idx_pending_session (session_id),
  CONSTRAINT fk_pending_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT fk_pending_session FOREIGN KEY (session_id) REFERENCES ai_chat_session (id),
  CONSTRAINT chk_pending_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED', 'FAILED')),
  CONSTRAINT chk_pending_expiry CHECK (expires_at > created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 写操作待确认动作';

CREATE TABLE ai_chat_message (
  id BIGINT NOT NULL AUTO_INCREMENT,
  session_id BIGINT NOT NULL,
  seq_no INT NOT NULL,
  role VARCHAR(16) NOT NULL,
  content MEDIUMTEXT NULL,
  tool_calls_json JSON NULL COMMENT '可选审计；不作为后续轮次消息回放',
  tool_call_id VARCHAR(128) NULL,
  tool_name VARCHAR(64) NULL,
  pending_action_id BIGINT NULL,
  model VARCHAR(64) NULL,
  prompt_tokens INT NULL,
  completion_tokens INT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_chat_message_seq (session_id, seq_no),
  KEY idx_chat_message_session_time (session_id, created_at),
  KEY idx_chat_message_pending (pending_action_id),
  CONSTRAINT fk_message_session FOREIGN KEY (session_id) REFERENCES ai_chat_session (id),
  CONSTRAINT fk_message_pending FOREIGN KEY (pending_action_id) REFERENCES ai_pending_action (id),
  CONSTRAINT chk_message_role CHECK (role IN ('USER', 'ASSISTANT', 'TOOL')),
  CONSTRAINT chk_message_seq CHECK (seq_no > 0),
  CONSTRAINT chk_message_tokens CHECK (
    (prompt_tokens IS NULL OR prompt_tokens >= 0)
    AND (completion_tokens IS NULL OR completion_tokens >= 0)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 对话业务消息';

CREATE TABLE ai_tool_invocation (
  id BIGINT NOT NULL AUTO_INCREMENT,
  request_id VARCHAR(64) NOT NULL,
  session_id BIGINT NULL,
  user_id BIGINT NOT NULL,
  tool_name VARCHAR(64) NOT NULL,
  tool_version VARCHAR(16) NOT NULL DEFAULT 'v1',
  mode VARCHAR(16) NOT NULL,
  args_redacted JSON NULL,
  result_code VARCHAR(64) NOT NULL,
  result_summary VARCHAR(1000) NULL,
  duration_ms INT NOT NULL DEFAULT 0,
  pending_action_id BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_tool_user_time (user_id, created_at),
  KEY idx_tool_name_time (tool_name, created_at),
  KEY idx_tool_request (request_id),
  KEY idx_tool_pending (pending_action_id),
  CONSTRAINT fk_tool_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT fk_tool_session FOREIGN KEY (session_id) REFERENCES ai_chat_session (id),
  CONSTRAINT fk_tool_pending FOREIGN KEY (pending_action_id) REFERENCES ai_pending_action (id),
  CONSTRAINT chk_tool_mode CHECK (mode IN ('READ', 'PENDING', 'CONFIRM', 'CANCEL')),
  CONSTRAINT chk_tool_duration CHECK (duration_ms >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 工具调用审计（仅追加、脱敏）';

-- =========================================================
-- 5. Seed roles (idempotent)
-- =========================================================
INSERT INTO sys_role (code, name, description) VALUES
  ('VOLUNTEER', '志愿者', '浏览活动、报名签到、查询本人记录并申请时长证明'),
  ('ORGANIZER', '组织者', '管理本人负责的志愿活动与报名名单'),
  ('ADMIN', '管理员', '档案审核、出勤更正、证明审核与系统管理')
ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description);
