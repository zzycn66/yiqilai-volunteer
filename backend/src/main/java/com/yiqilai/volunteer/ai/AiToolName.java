package com.yiqilai.volunteer.ai;

/** 暴露给模型的 7 个工具：2 个只读查询 + 5 个只创建待确认动作的写意图。 */
public enum AiToolName {
    QUERY_ACTIVITIES("query_activities", "READ"),
    QUERY_SERVICE_RECORDS("query_service_records", "READ"),
    REGISTER_ACTIVITY("register_activity", "PENDING"),
    WITHDRAW_REGISTRATION("withdraw_registration", "PENDING"),
    CHECK_IN_ACTIVITY("check_in_activity", "PENDING"),
    CHECK_OUT_ACTIVITY("check_out_activity", "PENDING"),
    APPLY_SERVICE_CERTIFICATE("apply_service_certificate", "PENDING");

    private final String toolName;
    private final String mode;

    AiToolName(String toolName, String mode) {
        this.toolName = toolName;
        this.mode = mode;
    }

    public String toolName() { return toolName; }
    public String mode() { return mode; }
    public boolean write() { return "PENDING".equals(mode); }

    public static AiToolName fromToolName(String name) {
        for (AiToolName t : values()) if (t.toolName.equals(name)) return t;
        throw new IllegalArgumentException("Unknown AI tool: " + name);
    }
}
