package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 一场模拟面试。作答过程落库，报告生成后固化，保证历史记录可复现。 */
@Entity
@Table(name = "interview_session", indexes = {
        @Index(name = "idx_session_started", columnList = "startedAt"),
        @Index(name = "idx_session_owner", columnList = "ownerId")
})
public class SessionEntity {

    @Id
    @Column(length = 40)
    private String id;

    /** 归属账号。跨账号既看不到、也删不掉别人的记录。 */
    @Column(length = 40)
    private String ownerId;

    @Column(nullable = false, length = 20)
    private String positionId;

    /** basic / standard / pressure */
    @Column(nullable = false, length = 20)
    private String level;

    /** text / voice */
    @Column(length = 10)
    private String mode;

    /** 业务线：campus（校园实训）/ enterprise（企业招聘）/ personal（个人练习）。旧数据为空时按 personal 处理。 */
    @Column(length = 24)
    private String bizLine;

    /** 本次面试的题目来源：manual（选岗）/ resume（简历推荐）/ weak（弱项专练）/ bank（题库指定） */
    @Column(length = 16)
    private String source;

    private int questionCount;

    /** 本场题目顺序，逗号分隔的题目 ID */
    @Column(length = 600)
    private String questionIds;

    @Column(nullable = false)
    private long startedAt;

    private Long endedAt;

    /** RUNNING / FINISHED */
    @Column(nullable = false, length = 16)
    private String status = "RUNNING";

    private Integer total;

    @Column(length = 4)
    private String grade;

    /** 当前题目下标 */
    private int cursor;

    /** 当前题已追问次数 */
    private int round;

    /** 已发出但尚未作答的追问文本：刷新页面时用它恢复「正在问什么」 */
    @Column(length = 600)
    private String pendingFollowUp;

    /** 上一轮追问的档位（hint/deep/edge）：第二轮必须换一档，不能把同一句再问一遍 */
    @Column(length = 12)
    private String pendingFollowType;

    @Column(columnDefinition = "text")
    private String dimsJson;

    @Column(columnDefinition = "text")
    private String reportJson;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public String getPositionId() { return positionId; }
    public void setPositionId(String positionId) { this.positionId = positionId; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getBizLine() { return bizLine; }
    public void setBizLine(String bizLine) { this.bizLine = bizLine; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public int getQuestionCount() { return questionCount; }
    public void setQuestionCount(int questionCount) { this.questionCount = questionCount; }
    public String getQuestionIds() { return questionIds; }
    public void setQuestionIds(String questionIds) { this.questionIds = questionIds; }
    public long getStartedAt() { return startedAt; }
    public void setStartedAt(long startedAt) { this.startedAt = startedAt; }
    public Long getEndedAt() { return endedAt; }
    public void setEndedAt(Long endedAt) { this.endedAt = endedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getTotal() { return total; }
    public void setTotal(Integer total) { this.total = total; }
    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }
    public int getCursor() { return cursor; }
    public void setCursor(int cursor) { this.cursor = cursor; }
    public int getRound() { return round; }
    public void setRound(int round) { this.round = round; }
    public String getPendingFollowUp() { return pendingFollowUp; }
    public void setPendingFollowUp(String pendingFollowUp) { this.pendingFollowUp = pendingFollowUp; }
    public String getPendingFollowType() { return pendingFollowType; }
    public void setPendingFollowType(String pendingFollowType) { this.pendingFollowType = pendingFollowType; }
    public String getDimsJson() { return dimsJson; }
    public void setDimsJson(String dimsJson) { this.dimsJson = dimsJson; }
    public String getReportJson() { return reportJson; }
    public void setReportJson(String reportJson) { this.reportJson = reportJson; }
}
