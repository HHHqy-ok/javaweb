package com.mocklens.web;

import com.mocklens.service.MistakeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 错题本接口：从报告同步缺失考点、复习清单、汇总与掌握标记。 */
@RestController
@RequestMapping("/api/mistakes")
public class MistakeController {

    private final MistakeService mistakes;

    public MistakeController(MistakeService mistakes) {
        this.mistakes = mistakes;
    }

    /** 从最近场次报告同步缺失考点到错题本。 */
    @PostMapping("/sync")
    public Map<String, Object> sync(HttpServletRequest http) {
        return mistakes.sync(uid(http));
    }

    /** 错题列表：mastered 过滤掌握状态，pos 过滤岗位。 */
    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) Boolean mastered,
                                    @RequestParam(required = false) String pos,
                                    HttpServletRequest http) {
        return mistakes.list(uid(http), mastered, pos);
    }

    /** 汇总：总数/已掌握/按岗位分布。 */
    @GetMapping("/summary")
    public Map<String, Object> summary(HttpServletRequest http) {
        return mistakes.summary(uid(http));
    }

    /** 标记或取消已掌握。 */
    @PostMapping("/{id}/master")
    public Map<String, Object> master(@PathVariable Long id, @RequestBody MasterReq req,
                                      HttpServletRequest http) {
        return mistakes.master(uid(http), id, req.mastered() == null || req.mastered());
    }

    public record MasterReq(Boolean mastered) {}

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }
}
