package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * 账号。密码只保存 PBKDF2 派生值与随机盐，不保存明文，也不保存可逆密文。
 */
@Entity
@Table(name = "app_user", indexes = @Index(name = "idx_user_name", columnList = "username", unique = true))
public class UserEntity {

    @Id
    @Column(length = 40)
    private String id;

    @Column(nullable = false, length = 32)
    private String username;

    @Column(nullable = false, length = 32)
    private String nickname;

    /**
     * 角色：student（默认，仅本人数据）/ admin（可跨学员查看汇总、管理业务线）。
     * 不加 not null：老版本数据库升级加列时，已有行填不了非空值会导致启动失败；
     * 历史行的 null 由 userView / 鉴权处统一兜底为 student，seed 时也会补齐。
     */
    @Column(length = 16)
    private String role = "student";

    /** 所属/关注的业务线 id（campus / enterprise / personal），可为空。 */
    @Column(length = 24)
    private String bizLine;

    @Column(nullable = false, length = 64)
    private String salt;

    @Column(nullable = false, length = 128)
    private String passwordHash;

    @Column(nullable = false)
    private long createdAt;

    private Long lastLoginAt;

    /**
     * 是否可用：管理员可停用账号。null 视为启用（老数据兜底）。
     * 停用后登录被拒、已有令牌在拦截器处失效。
     */
    private Boolean enabled;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getBizLine() { return bizLine; }
    public void setBizLine(String bizLine) { this.bizLine = bizLine; }
    public String getSalt() { return salt; }
    public void setSalt(String salt) { this.salt = salt; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public Long getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Long lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

    /** null 兜底为启用，方便老数据。 */
    public boolean isEnabled() { return enabled == null || enabled; }
}
