package com.yiqilai.volunteer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;
import java.time.LocalDate;

@TableName("service_record")
public class ServiceRecord {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long attendanceId;
    private Long activityId;
    private Long volunteerId;
    private String activityTitleSnapshot;
    private LocalDate serviceDate;
    private Integer effectiveMinutes;
    private String status;
    private Instant firstCompletedAt;
    private Instant lastAdjustedAt;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAttendanceId() { return attendanceId; }
    public void setAttendanceId(Long attendanceId) { this.attendanceId = attendanceId; }
    public Long getActivityId() { return activityId; }
    public void setActivityId(Long activityId) { this.activityId = activityId; }
    public Long getVolunteerId() { return volunteerId; }
    public void setVolunteerId(Long volunteerId) { this.volunteerId = volunteerId; }
    public String getActivityTitleSnapshot() { return activityTitleSnapshot; }
    public void setActivityTitleSnapshot(String activityTitleSnapshot) { this.activityTitleSnapshot = activityTitleSnapshot; }
    public LocalDate getServiceDate() { return serviceDate; }
    public void setServiceDate(LocalDate serviceDate) { this.serviceDate = serviceDate; }
    public Integer getEffectiveMinutes() { return effectiveMinutes; }
    public void setEffectiveMinutes(Integer effectiveMinutes) { this.effectiveMinutes = effectiveMinutes; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getFirstCompletedAt() { return firstCompletedAt; }
    public void setFirstCompletedAt(Instant firstCompletedAt) { this.firstCompletedAt = firstCompletedAt; }
    public Instant getLastAdjustedAt() { return lastAdjustedAt; }
    public void setLastAdjustedAt(Instant lastAdjustedAt) { this.lastAdjustedAt = lastAdjustedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}