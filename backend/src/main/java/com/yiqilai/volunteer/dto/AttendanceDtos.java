package com.yiqilai.volunteer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public final class AttendanceDtos {
    private AttendanceDtos() {}

    public record CheckInView(String id, String registrationId, String activityId, String status,
                              Instant checkInAt, Instant checkOutAt, String checkinSource) {}

    public record AttendanceView(String id, String registrationId, String activityId, String status,
                                 Instant checkInAt, Instant checkOutAt, Instant effectiveStartAt,
                                 Instant effectiveEndAt, int effectiveMinutes, String checkinSource,
                                 String checkoutSource, String exceptionCode, String exceptionNote) {}

    public record ServiceRecordView(String id, String attendanceId, String activityId, String activityTitle,
                                    LocalDate serviceDate, int effectiveMinutes, String status,
                                    Instant firstCompletedAt, Instant lastAdjustedAt) {}

    public record LedgerEntryView(String id, String entryType, long minutesDelta, long balanceAfter,
                                  String serviceRecordId, String attendanceId, LocalDate serviceDate,
                                  String bizKey, Instant occurredAt) {}

    public record CheckOutResult(AttendanceView attendance, ServiceRecordView serviceRecord,
                                 LedgerEntryView ledgerEntry, long totalMinutes, boolean duplicate) {}

    public record AppointmentItem(String registrationId, String registrationNo, String activityId, String title,
                                  String category, String location, LocalDate serviceDate, Instant startAt,
                                  Instant endAt, Instant registrationEndAt, Instant registrationStartAt,
                                  Instant checkinOpenAt, Instant checkinCloseAt, Instant checkoutOpenAt,
                                  Instant checkoutCloseAt, String activityStatus, String phase,
                                  String registrationStatus, String attendanceStatus, String attendanceId,
                                  Instant registeredAt, boolean cancelAllowed, int remaining) {}

    public record MinutesSummary(long totalMinutes, long totalHours, long remainingMinutes,
                                 java.util.List<ActivityMinutes> byActivity, java.util.List<MonthMinutes> byMonth) {}

    public record ActivityMinutes(String activityId, String title, long minutes) {}

    public record MonthMinutes(String month, long minutes) {}

    public record CorrectionRequest(
            @NotBlank String targetStatus,
            OffsetDateTime checkInAt,
            OffsetDateTime checkOutAt,
            @NotBlank @Size(max = 500) String reason,
            @Size(max = 512) String evidenceUrl) {}

    public record StatusMinutes(String status, int effectiveMinutes) {}

    public record Operator(String id, String displayName) {}

    public record CorrectionResult(String correctionId, String attendanceId, StatusMinutes before,
                                   StatusMinutes after, long minutesDelta, LedgerEntryView ledgerEntry,
                                   Operator operator, boolean noOp) {}
}
