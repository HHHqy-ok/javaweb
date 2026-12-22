package com.mocklens.web;

import com.mocklens.service.GoalService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 训练目标接口：定岗位目标分/场次，进度从已完成场次实时计算。 */
@RestController
@RequestMapping("/api/goals")
public class GoalController {

    private final GoalService goals;

    public GoalController(GoalService goals) {
        this.goals = goals;
    }

    /** 创建或更新目标（同岗位覆盖）。 */
    @PostMapping
    public Map<String, Object> save(@RequestBody GoalReq req, HttpServletRequest http) {
        return goals.save(uid(http), req.positionId(), req.targetScore(), req.targetSessions(), req.deadlineDays());
    }

    public record GoalReq(String positionId, Integer targetScore, Integer targetSessions, Integer deadlineDays) {}

    /** 我的目标列表（带实时进度）。 */
    @GetMapping
    public List<Map<String, Object>> list(HttpServletRequest http) {
        return goals.list(uid(http));
    }

    /** 全部目标的聚合进度。 */
    @GetMapping("/progress")
    public Map<String, Object> progress(HttpServletRequest http) {
        return goals.progress(uid(http));
    }

    /** 删除目标。 */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest http) {
        goals.delete(uid(http), id);
        return Map.of("deleted", id);
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }
}
