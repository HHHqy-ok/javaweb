package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.domain.AuthTokenEntity;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.repo.AuthTokenRepository;
import com.mocklens.repo.SessionRepository;
import com.mocklens.repo.UserRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 账号与登录态。
 *
 * 密码用 PBKDF2-HMAC-SHA256 加随机盐派生，只存派生值；令牌是 256 位随机串，
 * 服务端保存一份以便随时吊销，客户端每次请求带在 Authorization: Bearer 里。
 */
@Service
public class AuthService {

    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;
    private static final long TTL_MS = 7L * 24 * 60 * 60 * 1000;
    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,20}$");

    private static final String DEMO_USER = "demo";
    private static final String DEMO_PASS = "123456";

    private final UserRepository users;
    private final AuthTokenRepository tokens;
    private final SessionRepository sessions;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository users, AuthTokenRepository tokens, SessionRepository sessions) {
        this.users = users;
        this.tokens = tokens;
        this.sessions = sessions;
    }

    /* ============================================================
       注册 / 登录 / 登出
       ============================================================ */

    @Transactional
    public Map<String, Object> register(String username, String nickname, String password) {
        String name = username == null ? "" : username.trim();
        String nick = nickname == null ? "" : nickname.trim();
        String pwd = password == null ? "" : password;

        if (!USERNAME.matcher(name).matches()) {
            throw ApiException.badRequest("账号需为 3–20 位字母、数字或下划线");
        }
        if (pwd.length() < 6 || pwd.length() > 32) {
            throw ApiException.badRequest("密码长度需为 6–32 位");
        }
        if (nick.length() > 16) {
            throw ApiException.badRequest("昵称最多 16 个字");
        }
        if (users.existsByUsername(name)) {
            throw ApiException.conflict("该账号已被注册");
        }

        UserEntity u = new UserEntity();
        u.setId("u" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString(random.nextInt(1296), 36));
        u.setUsername(name);
        u.setNickname(nick.isEmpty() ? name : nick);
        String salt = newSalt();
        u.setSalt(salt);
        u.setPasswordHash(derive(pwd, salt));
        u.setCreatedAt(System.currentTimeMillis());
        u.setLastLoginAt(u.getCreatedAt());
        users.save(u);

        return issue(u);
    }

    @Transactional
    public Map<String, Object> login(String username, String password) {
        String name = username == null ? "" : username.trim();
        String pwd = password == null ? "" : password;
        if (name.isEmpty() || pwd.isEmpty()) throw ApiException.badRequest("请输入账号与密码");

        UserEntity u = users.findByUsername(name)
                .orElseThrow(() -> ApiException.unauthorized("账号或密码不正确"));

        String got = derive(pwd, u.getSalt());
        boolean ok = MessageDigest.isEqual(
                got.getBytes(StandardCharsets.UTF_8),
                u.getPasswordHash().getBytes(StandardCharsets.UTF_8));
        if (!ok) throw ApiException.unauthorized("账号或密码不正确");

        u.setLastLoginAt(System.currentTimeMillis());
        users.save(u);
        return issue(u);
    }

    @Transactional
    public void logout(String token) {
        if (token == null || token.isBlank()) return;
        tokens.deleteByToken(token);
    }

    /* ============================================================
       令牌校验
       ============================================================ */

    @Transactional(readOnly = true)
    public Optional<UserEntity> resolve(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        Optional<AuthTokenEntity> t = tokens.findByToken(token);
        if (t.isEmpty()) return Optional.empty();
        if (t.get().getExpiresAt() < System.currentTimeMillis()) return Optional.empty();
        return users.findById(t.get().getUserId());
    }

    public Map<String, Object> userView(UserEntity u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("nickname", u.getNickname());
        m.put("createdAt", u.getCreatedAt());
        m.put("lastLoginAt", u.getLastLoginAt());
        return m;
    }

    private Map<String, Object> issue(UserEntity u) {
        long now = System.currentTimeMillis();
        byte[] buf = new byte[32];
        random.nextBytes(buf);
        String token = hex(buf);

        AuthTokenEntity t = new AuthTokenEntity();
        t.setToken(token);
        t.setUserId(u.getId());
        t.setCreatedAt(now);
        t.setExpiresAt(now + TTL_MS);
        tokens.save(t);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", token);
        out.put("expiresAt", t.getExpiresAt());
        out.put("user", userView(u));
        return out;
    }

    /* ============================================================
       初始化：预置演示账号，并把升级前没有归属的记录收进来
       ============================================================ */

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        try {
            tokens.deleteByExpiresAtLessThan(System.currentTimeMillis());
        } catch (Exception ignored) {
            /* 首次启动表还没建好时忽略 */
        }

        UserEntity demo = users.findByUsername(DEMO_USER).orElse(null);
        if (demo == null) {
            demo = new UserEntity();
            demo.setId("u" + Long.toString(System.currentTimeMillis(), 36) + "demo");
            demo.setUsername(DEMO_USER);
            demo.setNickname("演示账号");
            String salt = newSalt();
            demo.setSalt(salt);
            demo.setPasswordHash(derive(DEMO_PASS, salt));
            demo.setCreatedAt(System.currentTimeMillis());
            users.save(demo);
        }

        // 多用户改造前产生的记录没有归属，统一挂到演示账号，避免历史凭空消失
        List<SessionEntity> legacy = sessions.findByOwnerIdIsNull();
        if (!legacy.isEmpty()) {
            for (SessionEntity s : legacy) s.setOwnerId(demo.getId());
            sessions.saveAll(legacy);
        }
    }

    /* ============================================================
       工具
       ============================================================ */

    private String newSalt() {
        byte[] buf = new byte[16];
        random.nextBytes(buf);
        return Base64.getEncoder().encodeToString(buf);
    }

    private static String derive(String password, String saltB64) {
        try {
            byte[] salt = Base64.getDecoder().decode(saltB64);
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS);
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return Base64.getEncoder().encodeToString(f.generateSecret(spec).getEncoded());
        } catch (Exception e) {
            throw new IllegalStateException("密码派生失败", e);
        }
    }

    private static String hex(byte[] buf) {
        StringBuilder sb = new StringBuilder(buf.length * 2);
        for (byte b : buf) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
