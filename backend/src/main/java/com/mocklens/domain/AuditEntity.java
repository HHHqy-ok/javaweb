package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * 管理端审计日志：管理员每一次敏感操作（下钻报告、停用账号、重置密码、
 * 处理反馈、下发督办提醒）都记一条流水，让"只读/治理"操作可追溯。
 */
@Entity
@Table(name = "admin_audit", indexes = {
        @Index(name = "idx_audit_created", columnList = "createdAt"),
        @Index(name = "idx_audit_admin", columnList = "adminId")
})
public class AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String adminId;

    @Column(nullable = false, length = 32)
    private String adminName;

    /** 动作类型：SESSION_VIEW / USER_DISABLE / USER_ENABLE / USER_RESET_PWD / FEEDBACK_HANDLE / GOAL_REMIND / CSV_EXPORT */
    @Column(nullable = false, length = 30)
    private String action;

    /** 操作对象：账号名、场次 id、反馈 id 等。 */
    @Column(length = 80)
    private String target;

    @Column(length = 300)
    private String detail;

    @Column(nullable = false)
    private long createdAt;

    public Long getId() { return id; }
    public String getAdminId() { return adminId; }
    public void setAdminId(String v) { adminId = v; }
    public String getAdminName() { return adminName; }
    public void setAdminName(String v) { adminName = v; }
    public String getAction() { return action; }
    public void setAction(String v) { action = v; }
    public String getTarget() { return target; }
    public void setTarget(String v) { target = v; }
    public String getDetail() { return detail; }
    public void setDetail(String v) { detail = v; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long v) { createdAt = v; }
}
