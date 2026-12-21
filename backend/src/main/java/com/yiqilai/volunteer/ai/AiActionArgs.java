package com.yiqilai.volunteer.ai;

/** 待确认动作持久化的强类型参数。未知字段在反序列化时由 ObjectMapper FAIL_ON_UNKNOWN_PROPERTIES 拒绝。 */
public final class AiActionArgs {
    private AiActionArgs() {}

    public record ActivityAction(String activityId) {}
    public record CertificateAction(String periodStart, String periodEnd, String purpose) {}
}
