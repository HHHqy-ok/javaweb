package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * 互证漏洞追踪（v2.3）：面试官互证发现的「真漏洞」生命周期。
 *
 * 一个漏洞 = 用户的一个弱项考点，跨会话持续追踪：
 * - 发现：互证收卷时「两个角色都没问到」的考点（missedCount 累计）；
 * - 验证：后续互证中被用户主动问出来（probedCount 累计，说明用户其实知道答案长什么样）；
 * - 修复：掌握度达标或用户手动标记，收口闭环。
 */
@Entity
@Table(name = "iv_loophole", indexes = {
        @Index(name = "idx_loophole_owner", columnList = "ownerId")
})
public class LoopholeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String ownerId;

    @Column(nullable = false, length = 60)
    private String tag;

    /** 首次发现来源：历史报告中该考点缺失的题目。 */
    @Column(length = 40)
    private String qid;

    @Column(length = 600)
    private String questionText;

    /** 用户当时的原话引用（证据链）。 */
    @Column(columnDefinition = "text")
    private String quote;

    @Column(length = 20)
    private String pos;

    private long foundAt;

    /** 后续互证中被用户问出来的次数。 */
    private int probedCount;

    private long lastProbedAt;

    /** 互证中仍两个角色都没碰到的次数。 */
    private int missedCount;

    private long lastMissedAt;

    /** 已修复：掌握度达标自动判定，或学员手动标记。 */
    private boolean resolved;

    private long resolvedAt;

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String v) { ownerId = v; }
    public String getTag() { return tag; }
    public void setTag(String v) { tag = v; }
    public String getQid() { return qid; }
    public void setQid(String v) { qid = v; }
    public String getQuestionText() { return questionText; }
    public void setQuestionText(String v) { questionText = v; }
    public String getQuote() { return quote; }
    public void setQuote(String v) { quote = v; }
    public String getPos() { return pos; }
    public void setPos(String v) { pos = v; }
    public long getFoundAt() { return foundAt; }
    public void setFoundAt(long v) { foundAt = v; }
    public int getProbedCount() { return probedCount; }
    public void setProbedCount(int v) { probedCount = v; }
    public long getLastProbedAt() { return lastProbedAt; }
    public void setLastProbedAt(long v) { lastProbedAt = v; }
    public int getMissedCount() { return missedCount; }
    public void setMissedCount(int v) { missedCount = v; }
    public long getLastMissedAt() { return lastMissedAt; }
    public void setLastMissedAt(long v) { lastMissedAt = v; }
    public boolean isResolved() { return resolved; }
    public void setResolved(boolean v) { resolved = v; }
    public long getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(long v) { resolvedAt = v; }
}
