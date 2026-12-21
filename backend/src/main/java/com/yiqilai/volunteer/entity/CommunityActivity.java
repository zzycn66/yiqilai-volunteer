package com.yiqilai.volunteer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;
import java.time.LocalDate;

@TableName("community_activity")
public class CommunityActivity {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String activityNo;
    private String title;
    private String coverUrl;
    private String description;
    private String category;
    private Long organizerId;
    private String location;
    private LocalDate serviceDate;
    private Instant registrationStartAt;
    private Instant registrationEndAt;
    private Instant startAt;
    private Instant endAt;
    private Instant checkinOpenAt;
    private Instant checkinCloseAt;
    private Instant checkoutOpenAt;
    private Instant checkoutCloseAt;
    private Integer capacity;
    private Integer bookedCount;
    private String status;
    private String cancelReason;
    private Instant publishedAt;
    private Instant cancelledAt;
    private Instant finishedAt;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getActivityNo() { return activityNo; }
    public void setActivityNo(String activityNo) { this.activityNo = activityNo; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCoverUrl() { return coverUrl; }
    public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Long getOrganizerId() { return organizerId; }
    public void setOrganizerId(Long organizerId) { this.organizerId = organizerId; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public LocalDate getServiceDate() { return serviceDate; }
    public void setServiceDate(LocalDate serviceDate) { this.serviceDate = serviceDate; }
    public Instant getRegistrationStartAt() { return registrationStartAt; }
    public void setRegistrationStartAt(Instant registrationStartAt) { this.registrationStartAt = registrationStartAt; }
    public Instant getRegistrationEndAt() { return registrationEndAt; }
    public void setRegistrationEndAt(Instant registrationEndAt) { this.registrationEndAt = registrationEndAt; }
    public Instant getStartAt() { return startAt; }
    public void setStartAt(Instant startAt) { this.startAt = startAt; }
    public Instant getEndAt() { return endAt; }
    public void setEndAt(Instant endAt) { this.endAt = endAt; }
    public Instant getCheckinOpenAt() { return checkinOpenAt; }
    public void setCheckinOpenAt(Instant checkinOpenAt) { this.checkinOpenAt = checkinOpenAt; }
    public Instant getCheckinCloseAt() { return checkinCloseAt; }
    public void setCheckinCloseAt(Instant checkinCloseAt) { this.checkinCloseAt = checkinCloseAt; }
    public Instant getCheckoutOpenAt() { return checkoutOpenAt; }
    public void setCheckoutOpenAt(Instant checkoutOpenAt) { this.checkoutOpenAt = checkoutOpenAt; }
    public Instant getCheckoutCloseAt() { return checkoutCloseAt; }
    public void setCheckoutCloseAt(Instant checkoutCloseAt) { this.checkoutCloseAt = checkoutCloseAt; }
    public Integer getCapacity() { return capacity; }
    public void setCapacity(Integer capacity) { this.capacity = capacity; }
    public Integer getBookedCount() { return bookedCount; }
    public void setBookedCount(Integer bookedCount) { this.bookedCount = bookedCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(Instant cancelledAt) { this.cancelledAt = cancelledAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}