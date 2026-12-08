package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * 登录令牌。客户端放在 Authorization: Bearer 里，服务端只保存令牌本身与过期时间，
 * 不做 JWT 签名——本项目没有跨服务校验需求，随机 256 位令牌足够，且可随时吊销。
 */
@Entity
@Table(name = "auth_token", indexes = @Index(name = "idx_token_user", columnList = "userId"))
public class AuthTokenEntity {

    @Id
    @Column(length = 64)
    private String token;

    @Column(nullable = false, length = 40)
    private String userId;

    @Column(nullable = false)
    private long createdAt;

    @Column(nullable = false)
    private long expiresAt;

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getExpiresAt() { return expiresAt; }
    public void setExpiresAt(long expiresAt) { this.expiresAt = expiresAt; }
}
