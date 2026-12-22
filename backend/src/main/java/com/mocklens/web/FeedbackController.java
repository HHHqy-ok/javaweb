package com.mocklens.web;

import com.mocklens.domain.UserEntity;
import com.mocklens.service.FeedbackService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 用户反馈：学员提交、管理员查看。 */
@RestController
@RequestMapping("/api")
public class FeedbackController {

    private final FeedbackService feedback;

    public FeedbackController(FeedbackService feedback) {
        this.feedback = feedback;
    }

    /** 提交反馈。 */
    @PostMapping("/feedback")
    public Map<String, Object> submit(@RequestBody FeedbackReq req, HttpServletRequest http) {
        return feedback.submit(uid(http), req.content(), req.contact());
    }

    public record FeedbackReq(String content, String contact) {}

    /** 管理员查看最近反馈（非管理员 403）。 */
    @GetMapping("/admin/feedback")
    public List<Map<String, Object>> list(HttpServletRequest http) {
        return feedback.listForAdmin((UserEntity) http.getAttribute("user"));
    }

    /** 学员查看自己提交的反馈与处理结果。 */
    @GetMapping("/feedback/mine")
    public List<Map<String, Object>> mine(HttpServletRequest http) {
        return feedback.mine((String) http.getAttribute("uid"));
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }
}
