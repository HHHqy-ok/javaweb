package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 每日打卡：一人一天一条，支撑连续学习天数统计。 */
@Entity
@Table(name = "study_checkin", indexes = {
        @Index(name = "idx_checkin_owner_day", columnList = "ownerId, checkin_day")
})
public class CheckinEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String ownerId;

    /** yyyy-MM-dd（本地时区）。列名用 checkin_day：day 是 H2 保留字。 */
    @Column(name = "checkin_day", nullable = false, length = 10)
    private String day;

    private long createdAt;

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String v) { ownerId = v; }
    public String getDay() { return day; }
    public void setDay(String v) { day = v; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long v) { createdAt = v; }
}
