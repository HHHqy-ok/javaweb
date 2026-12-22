package com.mocklens.web;

import com.mocklens.domain.UserEntity;
import com.mocklens.service.AdminService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理员接口：跨学员汇总与明细。
 * 身份从 AuthInterceptor 写入的 request attribute 取，前端传的 uid 一律不信任。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService admin;

    public AdminController(AdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview(HttpServletRequest req,
                                        @RequestParam(required = false) String biz) {
        return admin.overview(requireUser(req), biz);
    }

    /** 单场报告只读下钻：给运营方查看某一场的固化报告，不重新算分。 */
    @GetMapping("/sessions/{id}")
    public Map<String, Object> sessionDetail(@PathVariable String id, HttpServletRequest req) {
        return admin.sessionDetail(requireUser(req), id);
    }

    @GetMapping("/sessions")
    public Map<String, Object> sessions(HttpServletRequest req,
                                        @RequestParam(required = false) String biz,
                                        @RequestParam(defaultValue = "30") int limit) {
        return admin.sessions(requireUser(req), biz, limit);
    }

    /** 用户管理：全部账号及训练概况。支撑多用户运营与现场核对。 */
    @GetMapping("/users")
    public Map<String, Object> users(HttpServletRequest req) {
        return admin.users(requireUser(req));
    }

    private UserEntity requireUser(HttpServletRequest req) {
        return (UserEntity) req.getAttribute("user");
    }

    /** 六维跨学员分布：均分与低/中/高三档人数，定位普遍弱项。 */
    @GetMapping("/dims")
    public Map<String, Object> dims(HttpServletRequest req) {
        return admin.dimBreakdown(requireUser(req));
    }

    /** 全员训练目标与达成进度。 */
    @GetMapping("/goals")
    public List<Map<String, Object>> goals(HttpServletRequest req) {
        return admin.allGoals(requireUser(req));
    }
}
