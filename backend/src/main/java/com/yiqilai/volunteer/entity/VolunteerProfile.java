package com.yiqilai.volunteer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;
import java.time.LocalDate;

@TableName("volunteer_profile")
public class VolunteerProfile {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String volunteerNo;
    private byte[] realNameEnc;
    private byte[] mobileEnc;
    private String mobileHash;
    private String mobileLast4;
    private byte[] emergencyContactEnc;
    private String skills;
    private String serviceArea;
    private String status;
    private Long totalMinutes;
    private Instant verifiedAt;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getVolunteerNo() { return volunteerNo; }
    public void setVolunteerNo(String volunteerNo) { this.volunteerNo = volunteerNo; }
    public byte[] getRealNameEnc() { return realNameEnc; }
    public void setRealNameEnc(byte[] realNameEnc) { this.realNameEnc = realNameEnc; }
    public byte[] getMobileEnc() { return mobileEnc; }
    public void setMobileEnc(byte[] mobileEnc) { this.mobileEnc = mobileEnc; }
    public String getMobileHash() { return mobileHash; }
    public void setMobileHash(String mobileHash) { this.mobileHash = mobileHash; }
    public String getMobileLast4() { return mobileLast4; }
    public void setMobileLast4(String mobileLast4) { this.mobileLast4 = mobileLast4; }
    public byte[] getEmergencyContactEnc() { return emergencyContactEnc; }
    public void setEmergencyContactEnc(byte[] emergencyContactEnc) { this.emergencyContactEnc = emergencyContactEnc; }
    public String getSkills() { return skills; }
    public void setSkills(String skills) { this.skills = skills; }
    public String getServiceArea() { return serviceArea; }
    public void setServiceArea(String serviceArea) { this.serviceArea = serviceArea; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getTotalMinutes() { return totalMinutes; }
    public void setTotalMinutes(Long totalMinutes) { this.totalMinutes = totalMinutes; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}