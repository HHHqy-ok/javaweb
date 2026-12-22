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
import org.springframework.http.HttpStatus;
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
import java.util.concurrent.ConcurrentHashMap;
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
    private static final String ADMIN_USER = "admin";
    private static final String ADMIN_PASS = "Admin@123456";
    /** 自注册管理员所需邀请码，可用环境变量覆盖，避免任何人都能提权。 */
    private static final String ADMIN_CODE = System.getenv().getOrDefault("MOCKLENS_ADMIN_CODE", "MOCKLENS-ADMIN-2026");

    private final UserRepository users;
    private final AuthTokenRepository tokens;
    private final SessionRepository sessions;
    private final SecureRandom random = new SecureRandom();

    /** 登录失败锁定：同一账号连续 5 次失败锁 10 分钟（内存级，重启即清），防在线撞库。 */
    private static final int MAX_LOGIN_FAILS = 5;
    private static final long LOCK_MS = 10 * 60 * 1000L;
    /** key=账号名，value={连续失败次数, 锁定截止时间}。 */
    private final Map<String, long[]> loginFails = new ConcurrentHashMap<>();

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
        return register(username, nickname, password, "student", null, null);
    }

    /** 带角色与业务线的注册。申请 admin 必须提供正确邀请码，否则拒绝提权。 */
    @Transactional
    public Map<String, Object> register(String username, String nickname, String password,
                                        String role, String bizLine, String adminCode) {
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
        // 64 位随机熵，避免「同一毫秒 + 2 位随机」在并发注册时的撞 ID 可能
        byte[] idBuf = new byte[8];
        random.nextBytes(idBuf);
        u.setId("u" + hex(idBuf));
        String wantedRole = (role == null || role.isBlank()) ? "student" : role.trim().toLowerCase();
        if (!wantedRole.equals("student") && !wantedRole.equals("admin")) {
            throw ApiException.badRequest("角色只能是 student 或 admin");
        }
        if (wantedRole.equals("admin") && !ADMIN_CODE.equals(adminCode)) {
            throw ApiException.badRequest("管理员邀请码不正确");
        }
        String wantedBiz = (bizLine == null || bizLine.isBlank()) ? "personal" : bizLine.trim();
        if (!List.of("campus", "enterprise", "personal").contains(wantedBiz)) {
            throw ApiException.badRequest("未知业务线：" + wantedBiz);
        }

        u.setUsername(name);
        u.setNickname(nick.isEmpty() ? name : nick);
        u.setRole(wantedRole);
        u.setBizLine(wantedBiz);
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

        long now = System.currentTimeMillis();
        long[] f = loginFails.get(name);
        if (f != null && f[1] > now) {
            long mins = Math.max(1, (f[1] - now) / 60000);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "失败次数过多，账号已临时锁定，请约 " + mins + " 分钟后再试");
        }

        String got = derive(pwd, u.getSalt());
        boolean ok = MessageDigest.isEqual(
                got.getBytes(StandardCharsets.UTF_8),
                u.getPasswordHash().getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            recordLoginFail(name, now);
            throw ApiException.unauthorized("账号或密码不正确");
        }
        loginFails.remove(name);

        // 停用账号在密码校验之后统一拒绝（避免向攻击者泄露账号是否被停用）。
        if (!u.isEnabled()) throw ApiException.forbidden("账号已被管理员停用，如有疑问请联系管理员");

        u.setLastLoginAt(now);
        users.save(u);
        return issue(u);
    }

    /** 管理员重置学员密码：生成新盐与派生值，返回临时明文密码（仅此一次可见）。 */
    @Transactional
    public String adminResetPassword(UserEntity target, String rawPassword) {
        if (rawPassword == null || rawPassword.length() < 8 || rawPassword.length() > 64) {
            throw ApiException.badRequest("临时密码须为 8-64 位");
        }
        String salt = newSalt();
        target.setSalt(salt);
        target.setPasswordHash(derive(rawPassword, salt));
        users.save(target);
        return rawPassword;
    }

    private void recordLoginFail(String name, long now) {
        loginFails.compute(name, (k, v) -> {
            long count = (v == null || (v[1] > 0 && v[1] <= now)) ? 0 : v[0];
            return (count + 1 >= MAX_LOGIN_FAILS) ? new long[]{0, now + LOCK_MS} : new long[]{count + 1, 0};
        });
    }

    /** 修改个人资料：昵称与业务线（支撑同一账号在多业务间切换）。 */
    @Transactional
    public Map<String, Object> updateProfile(UserEntity u, String nickname, String bizLine) {
        if (nickname != null && !nickname.isBlank()) {
            String nick = nickname.trim();
            if (nick.length() > 16) throw ApiException.badRequest("昵称最多 16 个字");
            u.setNickname(nick);
        }
        if (bizLine != null && !bizLine.isBlank()) {
            String b = bizLine.trim();
            if (!List.of("campus", "enterprise", "personal").contains(b)) {
                throw ApiException.badRequest("未知业务线：" + b);
            }
            u.setBizLine(b);
        }
        users.save(u);
        return userView(u);
    }

    /** 修改密码：验证旧密码，新密码至少 8 位；改完旧令牌仍有效直到过期，建议前端改完重新登录。 */
    @Transactional
    public Map<String, Object> changePassword(UserEntity u, String oldPassword, String newPassword) {
        if (oldPassword == null || oldPassword.isBlank() || newPassword == null || newPassword.isBlank()) {
            throw ApiException.badRequest("旧密码与新密码都不能为空");
        }
        if (newPassword.length() < 8) throw ApiException.badRequest("新密码至少 8 位");
        if (newPassword.length() > 64) throw ApiException.badRequest("新密码最长 64 位");
        String got = derive(oldPassword, u.getSalt());
        boolean ok = MessageDigest.isEqual(
                got.getBytes(StandardCharsets.UTF_8),
                u.getPasswordHash().getBytes(StandardCharsets.UTF_8));
        if (!ok) throw ApiException.badRequest("旧密码不正确");
        u.setPasswordHash(derive(newPassword, u.getSalt()));
        users.save(u);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("changed", true);
        out.put("message", "密码已修改，请用新密码重新登录");
        return out;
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
        m.put("role", u.getRole() == null ? "student" : u.getRole());
        m.put("bizLine", u.getBizLine() == null ? "personal" : u.getBizLine());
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
            demo.setRole("student");
            demo.setBizLine("personal");
            String salt = newSalt();
            demo.setSalt(salt);
            demo.setPasswordHash(derive(DEMO_PASS, salt));
            demo.setCreatedAt(System.currentTimeMillis());
            users.save(demo);
        } else {
            if (demo.getRole() == null) demo.setRole("student");
            if (demo.getBizLine() == null) demo.setBizLine("personal");
            users.save(demo);
        }

        // 预置管理员账号：评委可直接登录体验跨学员汇总与业务线管理，无需申请邀请码
        UserEntity admin = users.findByUsername(ADMIN_USER).orElse(null);
        if (admin == null) {
            admin = new UserEntity();
            admin.setId("u" + Long.toString(System.currentTimeMillis(), 36) + "admin");
            admin.setUsername(ADMIN_USER);
            admin.setNickname("管理员");
            admin.setRole("admin");
            admin.setBizLine("enterprise");
            String salt = newSalt();
            admin.setSalt(salt);
            admin.setPasswordHash(derive(ADMIN_PASS, salt));
            admin.setCreatedAt(System.currentTimeMillis());
            users.save(admin);
        } else {
            if (!"admin".equals(admin.getRole())) { admin.setRole("admin"); users.save(admin); }
        }

        // 老数据库升级后 role 列允许为 null，这里把历史账号统一补齐为 student
        for (UserEntity u : users.findAll()) {
            boolean changed = false;
            if (u.getRole() == null || u.getRole().isBlank()) { u.setRole("student"); changed = true; }
            if (u.getBizLine() == null || u.getBizLine().isBlank()) { u.setBizLine("personal"); changed = true; }
            if (changed) users.save(u);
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
