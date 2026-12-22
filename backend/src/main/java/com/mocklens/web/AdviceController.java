package com.mocklens.web;

import com.mocklens.domain.UserEntity;
import com.mocklens.service.AdviceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 选岗决策接口。以登录用户为边界，uid 由 AuthInterceptor 写入 request attribute。
 *
 * 把「历史成绩 + 六维画像 + 业务线白名单」合成为「先练哪个岗、下一场怎么练」，
 * 与 /api/stats（回望过去）互补，这组接口面向下一步行动。
 */
@RestController
@RequestMapping("/api/advice")
public class AdviceController {

    private final AdviceService advice;

    public AdviceController(AdviceService advice) {
        this.advice = advice;
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }

    public record AskReq(String positionId, String question, String biz) {}

    /** 岗位适配度排行：biz=all 取全部，也可传 campus/enterprise/personal 过滤。 */
    @GetMapping("/positions")
    public Map<String, Object> positions(@RequestParam(defaultValue = "all") String biz,
                                         HttpServletRequest http) {
        return advice.positions(uid(http), biz);
    }

    /** 下一场训练计划：目标岗位、强度、题量、聚焦维度与岗位化追问风格提示。 */
    @GetMapping("/next")
    public Map<String, Object> next(@RequestParam(defaultValue = "all") String biz,
                                    HttpServletRequest http) {
        return advice.next(uid(http), biz);
    }

    /**
     * 选岗追问：选完岗之后围绕这个岗继续提问（如「这个岗看重什么」「我现在差在哪」）。
     * positionId 可空——为空时按适配度排行给跨岗位比较建议。
     */
    @PostMapping("/ask")
    public Map<String, Object> ask(@RequestBody AskReq req, HttpServletRequest http) {
        UserEntity u = (UserEntity) http.getAttribute("user");
        return advice.ask(u, req.positionId(), req.question(), req.biz());
    }
}
