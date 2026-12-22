package com.mocklens.config;

import com.mocklens.domain.UserEntity;
import com.mocklens.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Optional;

/**
 * 除注册/登录外的 /api/** 都要带令牌。
 * 校验通过后把用户写进 request attribute，控制器直接取，不再重复解析。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService auth;

    public AuthInterceptor(AuthService auth) {
        this.auth = auth;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(req.getMethod())) return true;

        String header = req.getHeader("Authorization");
        String token = (header != null && header.startsWith("Bearer "))
                ? header.substring(7).trim()
                : req.getHeader("X-Auth-Token");

        Optional<UserEntity> user = auth.resolve(token);
        if (user.isEmpty()) {
            res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            res.setCharacterEncoding("UTF-8");
            res.setContentType("application/json;charset=UTF-8");
            res.getWriter().write("{\"message\":\"登录状态已失效，请重新登录\"}");
            return false;
        }

        // 被管理员停用的账号：已有令牌立即失效，接口一律 403。
        if (!user.get().isEnabled()) {
            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
            res.setCharacterEncoding("UTF-8");
            res.setContentType("application/json;charset=UTF-8");
            res.getWriter().write("{\"message\":\"账号已被管理员停用，如有疑问请联系管理员\"}");
            return false;
        }

        req.setAttribute("uid", user.get().getId());
        req.setAttribute("user", user.get());
        return true;
    }
}
