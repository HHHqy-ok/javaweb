package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 训练目标：学员为某岗位定的目标分与目标场次，进度从已完成场次实时计算。 */
@Entity
@Table(name = "training_goal", indexes = {
        @Index(name = "idx_goal_owner", columnList = "ownerId")
})
public class GoalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String ownerId;

    @Column(nullable = false, length = 20)
    private String positionId;

    /** 目标总分 1-100。 */
    private int targetScore;

    /** 目标完成场次 1-50。 */
    private int targetSessions;

    /** 目标天数（可选）：用于倒计时提示。 */
    private Integer deadlineDays;

    private long createdAt;

    /** 管理员督办提醒：内容 + 时间，学员端目标卡上展示。 */
    @Column(length = 200)
    private String remindMsg;

    private Long remindAt;

    public Long getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String v) { ownerId = v; }
    public String getPositionId() { return positionId; }
    public void setPositionId(String v) { positionId = v; }
    public int getTargetScore() { return targetScore; }
    public void setTargetScore(int v) { targetScore = v; }
    public int getTargetSessions() { return targetSessions; }
    public void setTargetSessions(int v) { targetSessions = v; }
    public Integer getDeadlineDays() { return deadlineDays; }
    public void setDeadlineDays(Integer v) { deadlineDays = v; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long v) { createdAt = v; }

    public String getRemindMsg() { return remindMsg; }
    public void setRemindMsg(String v) { remindMsg = v; }
    public Long getRemindAt() { return remindAt; }
    public void setRemindAt(Long v) { remindAt = v; }
}
