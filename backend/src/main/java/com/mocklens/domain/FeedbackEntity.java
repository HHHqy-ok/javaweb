package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 用户反馈：学员提交的产品意见，管理员在后台统一查看与处理。 */
@Entity
@Table(name = "user_feedback", indexes = {
        @Index(name = "idx_feedback_created", columnList = "createdAt")
})
public class FeedbackEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String ownerId;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(length = 60)
    private String contact;

    private long createdAt;

    /** WAITING / DONE / IGNORED */
    @Column(nullable = false, length = 10)
    private String status = "WAITING";

    /** 管理员的处理意见（处理时填写，学员端可见）。 */
    @Column(columnDefinition = "text")
    private String reply;

    private Long handledAt;

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String v) { ownerId = v; }
    public String getContent() { return content; }
    public void setContent(String v) { content = v; }
    public String getContact() { return contact; }
    public void setContact(String v) { contact = v; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long v) { createdAt = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
    public String getReply() { return reply; }
    public void setReply(String v) { reply = v; }
    public Long getHandledAt() { return handledAt; }
    public void setHandledAt(Long v) { handledAt = v; }
}
