package com.yiqilai.volunteer.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "请求参数不正确，请检查后重试"),
    AUTH_REQUIRED(HttpStatus.UNAUTHORIZED, "请先登录"),
    AUTH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "登录已过期，请重新登录"),
    AUTH_BAD_CREDENTIALS(HttpStatus.UNAUTHORIZED, "账号或密码不正确"),
    AUTH_REFRESH_INVALID(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录"),
    AUTH_ACCOUNT_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "登录失败次数过多，请稍后再试"),
    AUTH_ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "账号已停用，请联系管理员"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "记录不存在或你暂无权限查看"),
    PROFILE_NOT_ACTIVE(HttpStatus.FORBIDDEN, "志愿者档案尚未生效，请等待管理员核实"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "记录不存在或你暂无权限查看"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "请求方式不支持"),
    CONFLICT(HttpStatus.CONFLICT, "数据状态已变化，请刷新后重试"),
    VALIDATION_CONFLICT(HttpStatus.CONFLICT, "提交的信息与已有记录冲突"),
    REG_CAPACITY_FULL(HttpStatus.CONFLICT, "名额刚刚用完，本次报名未完成。可以刷新活动或看看其他活动。"),
    REG_WINDOW_CLOSED(HttpStatus.CONFLICT, "当前不在报名时间内，本次未报名。"),
    REG_ALREADY_CANCELLED(HttpStatus.CONFLICT, "退出后释放名额，本次活动不可再次报名。"),
    REG_ACTIVITY_CANCELLED(HttpStatus.CONFLICT, "活动已取消，本次报名已失效。"),
    REG_CANCEL_NOT_ALLOWED(HttpStatus.CONFLICT, "这次报名已不可自助退出。如因特殊情况需要帮助，请联系活动组织方。"),
    REG_NOT_FOUND(HttpStatus.NOT_FOUND, "未找到这条报名记录"),
    ACTIVITY_NOT_OPEN(HttpStatus.CONFLICT, "活动当前未开放办理"),
    ACTIVITY_STATE_CONFLICT(HttpStatus.CONFLICT, "活动状态已变化，请刷新后重试"),
    ACTIVITY_CANCEL_NOT_ALLOWED(HttpStatus.CONFLICT, "当前已超过可取消活动的时间"),
    ACTIVITY_HAS_ATTENDANCE(HttpStatus.CONFLICT, "已有志愿者签到，活动不能取消"),
    CHECKIN_WINDOW_CLOSED(HttpStatus.CONFLICT, "当前不在签到时间内。请在签到开放时段内办理，或联系现场组织者。"),
    CHECKOUT_WINDOW_CLOSED(HttpStatus.CONFLICT, "当前不在签退时间内，本次未完成签退。请联系活动组织方说明情况。"),
    ATTENDANCE_NOT_FOUND(HttpStatus.CONFLICT, "未找到这场活动的有效报名或签到记录，本次未签退。"),
    ATTENDANCE_NOT_CHECKED_IN(HttpStatus.CONFLICT, "还没有签到记录，请先完成签到再签退。"),
    ATTENDANCE_NOT_FINAL(HttpStatus.CONFLICT, "当前出勤尚未结束，暂不能更正"),
    ATTENDANCE_STATE_CONFLICT(HttpStatus.CONFLICT, "出勤状态已变化，请刷新后重试"),
    ATTENDANCE_EXCEPTION_RECORDED(HttpStatus.UNPROCESSABLE_ENTITY, "签退情况已记录，本次时长待管理员核实，核实前暂不计入有效时长。"),
    ATTENDANCE_CORRECTION_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "更正后的服务时长不满足核算规则"),
    CERT_PERIOD_EMPTY(HttpStatus.UNPROCESSABLE_ENTITY, "所选期间没有可计入的有效服务时长。可以调整期间，或先完成志愿服务。"),
    CERT_PENDING_EXISTS(HttpStatus.CONFLICT, "你已有一份时长证明在审核中。可前往“时长证明”查看进度或撤回。"),
    CERT_SNAPSHOT_STALE(HttpStatus.CONFLICT, "服务记录在提交后发生了变化，这份快照需要重新确认。请撤回后重新申请。"),
    CERT_ALREADY_FINAL(HttpStatus.CONFLICT, "这份申请已处理完成，以最新状态为准。"),
    CERT_NOT_WITHDRAWABLE(HttpStatus.CONFLICT, "当前状态不可撤回，请刷新查看最新进度"),
    CERT_INVALID_PERIOD(HttpStatus.BAD_REQUEST, "证明期间不正确，请重新选择"),
    PROFILE_NOT_FOUND(HttpStatus.NOT_FOUND, "未找到志愿者档案"),
    PROFILE_STATE_CONFLICT(HttpStatus.CONFLICT, "档案状态已变化，请刷新后重试"),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "未找到账号"),
    USER_STATE_CONFLICT(HttpStatus.CONFLICT, "账号状态不支持当前操作"),
    TOKEN_REUSE_DETECTED(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录"),
    PENDING_ACTION_EXPIRED(HttpStatus.GONE, "这张确认卡已过期，本次未执行。需要时请重新发起。"),
    PENDING_ACTION_STATE_CONFLICT(HttpStatus.CONFLICT, "这张确认卡的状态已变化，请查看最新结果。"),
    PENDING_ACTION_CANCELLED(HttpStatus.CONFLICT, "这张确认卡已取消，本次未执行。"),
    PENDING_ACTION_NOT_FOUND(HttpStatus.NOT_FOUND, "未找到这张确认卡，或你无权查看"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "操作太频繁，请稍后再试。"),
    AI_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "提问或办理有点频繁，请稍等片刻再试。"),
    AI_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "志愿服务助手暂停服务中。活动列表、报名和时长证明页面仍可使用。"),
    AI_UPSTREAM_TIMEOUT(HttpStatus.SERVICE_UNAVAILABLE, "助手这次响应超时，未生成待确认动作。可以重试，或直接前往对应页面办理。"),
    AI_UPSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "助手暂时不可用。已办理的服务记录不受影响。"),
    AI_TOOL_LIMIT_EXCEEDED(HttpStatus.BAD_GATEWAY, "这个问题需要查询的信息较多，本次未完成回答。请缩小到一场活动或一项服务后再试。"),
    AI_EMPTY_RESPONSE(HttpStatus.BAD_GATEWAY, "助手这次没有返回内容，请重试。"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "系统暂时繁忙，请稍后再试。");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() { return status; }
    public String message() { return message; }
}
