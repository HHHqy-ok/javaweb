package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 错题本条目：某学员在某题上反复丢分的缺失考点，报告同步后沉淀下来。 */
@Entity
@Table(name = "mistake_item", indexes = {
        @Index(name = "idx_mistake_owner", columnList = "ownerId")
})
public class MistakeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String ownerId;

    @Column(nullable = false, length = 40)
    private String qid;

    @Column(length = 20)
    private String pos;

    @Column(nullable = false, length = 600)
    private String questionText;

    /** 缺失考点 tag，逗号分隔；再次同步时取并集。 */
    @Column(columnDefinition = "text")
    private String missingTags;

    @Column(length = 40)
    private String ref;

    /** 已掌握：学员手动标记，或补练后该题不再缺考点时自动标记。 */
    private boolean mastered;

    private long createdAt;
    private long updatedAt;

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String v) { ownerId = v; }
    public String getQid() { return qid; }
    public void setQid(String v) { qid = v; }
    public String getPos() { return pos; }
    public void setPos(String v) { pos = v; }
    public String getQuestionText() { return questionText; }
    public void setQuestionText(String v) { questionText = v; }
    public String getMissingTags() { return missingTags; }
    public void setMissingTags(String v) { missingTags = v; }
    public String getRef() { return ref; }
    public void setRef(String v) { ref = v; }
    public boolean isMastered() { return mastered; }
    public void setMastered(boolean v) { mastered = v; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long v) { createdAt = v; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long v) { updatedAt = v; }
}
