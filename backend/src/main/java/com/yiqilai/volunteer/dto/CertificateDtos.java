package com.yiqilai.volunteer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;

public final class CertificateDtos {
    private CertificateDtos() {}

    public record ApplyRequest(@NotNull LocalDate periodStart, @NotNull LocalDate periodEnd,
                               @NotBlank @Size(max = 255) String purpose) {}

    public record ReviewRequest(@NotBlank String decision, @Size(max = 500) String comment) {}

    public record CertificateView(String id, String applicationNo, String volunteerId, String volunteerName,
                                  String volunteerNo, LocalDate periodStart, LocalDate periodEnd, String purpose,
                                  long totalMinutes, int serviceCount, String status, String snapshotHash,
                                  String verificationCode, Instant issuedAt, Instant createdAt,
                                  Instant reviewedAt, String reviewComment, String snapshotJson) {}

    public record VerifyResult(boolean valid, String holderDisplayName, String organization,
                               LocalDate periodStart, LocalDate periodEnd, Long totalMinutes,
                               Instant issuedAt) {}
}
