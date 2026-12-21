package com.yiqilai.volunteer.dto;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class ActivityDtos {
    private ActivityDtos() {}

    public record UpsertRequest(
            @NotBlank @Size(max = 128) String title,
            @Size(max = 5000) String description,
            @Size(max = 32) String category,
            @Size(max = 255) String coverUrl,
            @NotBlank @Size(max = 255) String location,
            @NotNull OffsetDateTime registrationStartAt,
            @NotNull OffsetDateTime registrationEndAt,
            @NotNull OffsetDateTime startAt,
            @NotNull OffsetDateTime endAt,
            @NotNull OffsetDateTime checkinOpenAt,
            @NotNull OffsetDateTime checkinCloseAt,
            @NotNull OffsetDateTime checkoutOpenAt,
            @NotNull OffsetDateTime checkoutCloseAt,
            @NotNull @Min(1) @Max(100000) Integer capacity) {}

    public record CancelRequest(@NotBlank @Size(max = 255) String reason) {}

    public record Organization(String id, String displayName) {}

    public record MyParticipation(boolean registered, String registrationId, String registrationStatus, String attendanceStatus) {}

    public record ActivityView(
            String id, String activityNo, String title, String coverUrl, String description, String category,
            String location, LocalDate serviceDate,
            Instant registrationStartAt, Instant registrationEndAt, Instant startAt, Instant endAt,
            Instant checkinOpenAt, Instant checkinCloseAt, Instant checkoutOpenAt, Instant checkoutCloseAt,
            int capacity, int bookedCount, int remaining, String status, String phase, String cancelReason,
            Organization organization, MyParticipation myParticipation) {}

    public record RosterItem(String registrationId, String registrationNo, String volunteerId, String realName,
                             String mobileMasked, String volunteerNo, String status, String source,
                             Instant registeredAt, String attendanceStatus, Instant checkInAt, Instant checkOutAt,
                             Integer effectiveMinutes) {}

    public record AttendanceAdminItem(String id, String activityId, String activityTitle, String registrationId,
                                      String volunteerId, String realName, String volunteerNo, String status,
                                      Instant checkInAt, Instant checkOutAt, int effectiveMinutes,
                                      String checkinSource, String checkoutSource, String exceptionCode,
                                      String exceptionNote, String verifiedBy, Instant verifiedAt) {}
}
