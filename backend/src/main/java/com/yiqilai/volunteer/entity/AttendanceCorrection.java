package com.yiqilai.volunteer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;
import java.time.LocalDate;

@TableName("attendance_correction")
public class AttendanceCorrection {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long attendanceId;
    private Long volunteerId;
    private String beforeStatus;
    private String afterStatus;
    private Integer beforeMinutes;
    private Integer afterMinutes;
    private Integer minutesDelta;
    private String reason;
    private String evidenceUrl;
    private String beforeJson;
    private String afterJson;
    private Long operatorId;
    private String requestId;
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAttendanceId() { return attendanceId; }
    public void setAttendanceId(Long attendanceId) { this.attendanceId = attendanceId; }
    public Long getVolunteerId() { return volunteerId; }
    public void setVolunteerId(Long volunteerId) { this.volunteerId = volunteerId; }
    public String getBeforeStatus() { return beforeStatus; }
    public void setBeforeStatus(String beforeStatus) { this.beforeStatus = beforeStatus; }
    public String getAfterStatus() { return afterStatus; }
    public void setAfterStatus(String afterStatus) { this.afterStatus = afterStatus; }
    public Integer getBeforeMinutes() { return beforeMinutes; }
    public void setBeforeMinutes(Integer beforeMinutes) { this.beforeMinutes = beforeMinutes; }
    public Integer getAfterMinutes() { return afterMinutes; }
    public void setAfterMinutes(Integer afterMinutes) { this.afterMinutes = afterMinutes; }
    public Integer getMinutesDelta() { return minutesDelta; }
    public void setMinutesDelta(Integer minutesDelta) { this.minutesDelta = minutesDelta; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getEvidenceUrl() { return evidenceUrl; }
    public void setEvidenceUrl(String evidenceUrl) { this.evidenceUrl = evidenceUrl; }
    public String getBeforeJson() { return beforeJson; }
    public void setBeforeJson(String beforeJson) { this.beforeJson = beforeJson; }
    public String getAfterJson() { return afterJson; }
    public void setAfterJson(String afterJson) { this.afterJson = afterJson; }
    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}