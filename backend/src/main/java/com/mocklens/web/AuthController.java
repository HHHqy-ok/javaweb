package com.mocklens.web;

import com.mocklens.common.ApiException;
import com.mocklens.domain.UserEntity;
import com.mocklens.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 注册、登录、当前用户、退出。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    public record RegisterReq(String username, String nickname, String password,
                              String role, String bizLine, String adminCode) {}

    public record LoginReq(String username, String password) {}

    public record ProfileReq(String nickname, String bizLine) {}

    /** 修改个人资料：昵称、业务线。业务线切换支撑同一账号服务多个业务。 */
    @PostMapping("/profile")
    public Map<String, Object> profile(@RequestBody ProfileReq req, HttpServletRequest http) {
        UserEntity u = (UserEntity) http.getAttribute("user");
        return auth.updateProfile(u, req.nickname(), req.bizLine());
    }

    /** 修改密码：验证旧密码后更新，新密码至少 8 位。 */
    @PostMapping("/password")
    public Map<String, Object> password(@RequestBody PasswordReq req, HttpServletRequest http) {
        UserEntity u = (UserEntity) http.getAttribute("user");
        return auth.changePassword(u, req.oldPassword(), req.newPassword());
    }

    public record PasswordReq(String oldPassword, String newPassword) {}

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody RegisterReq req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(auth.register(req.username(), req.nickname(), req.password(),
                        req.role(), req.bizLine(), req.adminCode()));
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginReq req) {
        return auth.login(req.username(), req.password());
    }

    /** 前端每次刷新先调这个，令牌还有效就直接进首页。 */
    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest req) {
        UserEntity u = (UserEntity) req.getAttribute("user");
        if (u == null) throw ApiException.unauthorized("请先登录");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", auth.userView(u));
        return out;
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String header,
                                       @RequestHeader(value = "X-Auth-Token", required = false) String alt) {
        String token = null;
        if (header != null && header.startsWith("Bearer ")) token = header.substring(7).trim();
        else if (alt != null) token = alt.trim();
        auth.logout(token);
        return ResponseEntity.noContent().build();
    }
}
