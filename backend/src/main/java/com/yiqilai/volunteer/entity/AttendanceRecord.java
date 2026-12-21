package com.yiqilai.volunteer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;
import java.time.LocalDate;

@TableName("attendance_record")
public class AttendanceRecord {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long registrationId;
    private Long activityId;
    private Long volunteerId;
    private String status;
    private Instant checkInAt;
    private Instant checkOutAt;
    private String checkinSource;
    private String checkoutSource;
    private Integer effectiveMinutes;
    private String exceptionCode;
    private String exceptionNote;
    private Long verifiedBy;
    private Instant verifiedAt;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRegistrationId() { return registrationId; }
    public void setRegistrationId(Long registrationId) { this.registrationId = registrationId; }
    public Long getActivityId() { return activityId; }
    public void setActivityId(Long activityId) { this.activityId = activityId; }
    public Long getVolunteerId() { return volunteerId; }
    public void setVolunteerId(Long volunteerId) { this.volunteerId = volunteerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCheckInAt() { return checkInAt; }
    public void setCheckInAt(Instant checkInAt) { this.checkInAt = checkInAt; }
    public Instant getCheckOutAt() { return checkOutAt; }
    public void setCheckOutAt(Instant checkOutAt) { this.checkOutAt = checkOutAt; }
    public String getCheckinSource() { return checkinSource; }
    public void setCheckinSource(String checkinSource) { this.checkinSource = checkinSource; }
    public String getCheckoutSource() { return checkoutSource; }
    public void setCheckoutSource(String checkoutSource) { this.checkoutSource = checkoutSource; }
    public Integer getEffectiveMinutes() { return effectiveMinutes; }
    public void setEffectiveMinutes(Integer effectiveMinutes) { this.effectiveMinutes = effectiveMinutes; }
    public String getExceptionCode() { return exceptionCode; }
    public void setExceptionCode(String exceptionCode) { this.exceptionCode = exceptionCode; }
    public String getExceptionNote() { return exceptionNote; }
    public void setExceptionNote(String exceptionNote) { this.exceptionNote = exceptionNote; }
    public Long getVerifiedBy() { return verifiedBy; }
    public void setVerifiedBy(Long verifiedBy) { this.verifiedBy = verifiedBy; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}