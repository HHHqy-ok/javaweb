package com.mocklens.web;

import com.mocklens.service.InterviewerService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 面试官视角模式接口：用户当面试官，盘问有缺陷的 AI 候选人。
 * 会话绑定登录用户，换人访问返回 403。
 */
@RestController
@RequestMapping("/api/interviewer")
public class InterviewerController {

    private final InterviewerService interviewer;

    public InterviewerController(InterviewerService interviewer) {
        this.interviewer = interviewer;
    }

    /** 开局：指定岗位与题量，生成第一位「只准备了一半」的候选人。题量缺省 3（服务端夹在 1–5）。
     *  focusTag 非空进入专项盘问：只出含该考点的题，且该考点强制隐藏（v2.4 漏洞板一键盘问）。 */
    @PostMapping("/start")
    public Map<String, Object> start(@RequestBody StartReq req, HttpServletRequest http) {
        int qCount = req.qCount() == null ? 3 : req.qCount();
        return interviewer.start(uid(http), req.positionId(), qCount, req.focusTag());
    }

    public record StartReq(String positionId, Integer qCount, String focusTag) {}

    /** 提问：命中隐藏考点关键词，候选人会补充说出来。 */
    @PostMapping("/{id}/ask")
    public Map<String, Object> ask(@PathVariable String id, @RequestBody AskReq req, HttpServletRequest http) {
        return interviewer.ask(uid(http), id, req.question());
    }

    public record AskReq(String question) {}

    /** 主动换下一题；最后一题之后自动返回提问质量报告。 */
    @PostMapping("/{id}/next")
    public Map<String, Object> next(@PathVariable String id, HttpServletRequest http) {
        return interviewer.next(uid(http), id);
    }

    /** 收卷：提问质量分 + 逐题挖掘复盘 + 提升建议。 */
    @PostMapping("/{id}/finish")
    public Map<String, Object> finish(@PathVariable String id, HttpServletRequest http) {
        return interviewer.finish(uid(http), id);
    }

    /** 漏洞追踪板（v2.3）：跨会话聚合互证真漏洞的演化状态：发现 → 盘问验证 → 修复。 */
    @org.springframework.web.bind.annotation.GetMapping("/loopholes")
    public Map<String, Object> loopholes(HttpServletRequest http) {
        return interviewer.loopholes(uid(http));
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }
}
