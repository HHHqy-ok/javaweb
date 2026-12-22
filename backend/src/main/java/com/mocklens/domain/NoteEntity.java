package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 学习笔记：练完随手记，可关联题目与场次。 */
@Entity
@Table(name = "study_note", indexes = {
        @Index(name = "idx_note_owner", columnList = "ownerId")
})
public class NoteEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String ownerId;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(length = 40)
    private String refQid;

    @Column(length = 40)
    private String refSessionId;

    private long createdAt;

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String v) { ownerId = v; }
    public String getContent() { return content; }
    public void setContent(String v) { content = v; }
    public String getRefQid() { return refQid; }
    public void setRefQid(String v) { refQid = v; }
    public String getRefSessionId() { return refSessionId; }
    public void setRefSessionId(String v) { refSessionId = v; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long v) { createdAt = v; }
}
