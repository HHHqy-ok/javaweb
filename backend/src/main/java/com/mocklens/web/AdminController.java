package com.mocklens.web;

import com.mocklens.domain.UserEntity;
import com.mocklens.service.AdminService;
import com.mocklens.service.AuditService;
import com.mocklens.service.FeedbackService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
    private final AuditService audit;
    private final FeedbackService feedback;

    public AdminController(AdminService admin, AuditService audit, FeedbackService feedback) {
        this.admin = admin;
        this.audit = audit;
        this.feedback = feedback;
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

    /* ============================================================
       v2.0 新增：账号治理 / 反馈处理 / 目标督办 / 审计 / CSV 导出
       ============================================================ */

    public record UserStatusReq(Boolean enabled) {}

    /** 停用或启用学员账号（不能操作自己与管理员）。 */
    @PutMapping("/users/{id}/status")
    public Map<String, Object> setUserStatus(@PathVariable String id,
                                             @RequestBody UserStatusReq body,
                                             HttpServletRequest req) {
        return admin.setUserStatus(requireUser(req), id, Boolean.TRUE.equals(body.enabled()));
    }

    /** 重置学员密码，返回一次性临时密码。 */
    @PutMapping("/users/{id}/password")
    public Map<String, Object> resetPassword(@PathVariable String id, HttpServletRequest req) {
        return admin.resetPassword(requireUser(req), id);
    }

    /** 删除学员账号（v2.4）：级联清理其全部训练数据，审计留痕。不能删自己与管理员。 */
    @org.springframework.web.bind.annotation.DeleteMapping("/users/{id}")
    public Map<String, Object> deleteUser(@PathVariable String id, HttpServletRequest req) {
        return admin.deleteUser(requireUser(req), id);
    }

    /** 学员漏洞生命周期视图（v2.4）：按学员查看漏洞档案与状态推进。 */
    @GetMapping("/users/{id}/loopholes")
    public Map<String, Object> userLoopholes(@PathVariable String id, HttpServletRequest req) {
        return admin.userLoopholes(requireUser(req), id);
    }

    public record FeedbackHandleReq(String status, String reply) {}

    /** 处理学员反馈：标记状态并回复，学员端可见。 */
    @PutMapping("/feedback/{id}")
    public Map<String, Object> handleFeedback(@PathVariable Long id,
                                              @RequestBody FeedbackHandleReq body,
                                              HttpServletRequest req) {
        return feedback.handle(requireUser(req), id, body.status(), body.reply());
    }

    public record GoalRemindReq(String message) {}

    /** 给学员的训练目标下发督办提醒。 */
    @PutMapping("/goals/{id}/remind")
    public Map<String, Object> remindGoal(@PathVariable Long id,
                                          @RequestBody GoalRemindReq body,
                                          HttpServletRequest req) {
        return admin.remindGoal(requireUser(req), id, body.message());
    }

    /** 审计日志：管理员的敏感操作流水（最近 100 条）。 */
    @GetMapping("/audit")
    public List<Map<String, Object>> audit(HttpServletRequest req) {
        return audit.list(requireUser(req));
    }

    /** 场次明细导出 CSV（UTF-8 BOM，Excel 直接打开）。 */
    @GetMapping(value = "/sessions.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> sessionsCsv(HttpServletRequest req,
                                              @RequestParam(required = false) String biz) {
        byte[] body = admin.sessionsCsv(requireUser(req), biz);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=sessions.csv")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    /** 用户列表导出 CSV。 */
    @GetMapping(value = "/users.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> usersCsv(HttpServletRequest req) {
        byte[] body = admin.usersCsv(requireUser(req));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=users.csv")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }
}
