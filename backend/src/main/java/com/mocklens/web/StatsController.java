package com.mocklens.web;

import com.mocklens.service.MasteryService;
import com.mocklens.service.StatsService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 能力成长分析接口。全部以登录用户为边界，uid 由 AuthInterceptor 校验令牌后写入。
 *
 * 这组接口只读复用各场报告已固化的评分数据，把「单场评估」升级为「持续提升」：
 * 前端据此生成能力总览、六维雷达、成长曲线与弱项复习建议。
 */
@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsService stats;
    private final MasteryService mastery;

    public StatsController(StatsService stats, MasteryService mastery) {
        this.stats = stats;
        this.mastery = mastery;
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }

    /** 能力总览：场次、均分、最高分、进步幅度、等级分布、活跃度。 */
    @GetMapping("/overview")
    public Map<String, Object> overview(HttpServletRequest http) {
        return stats.overview(uid(http));
    }

    /** 六维雷达画像：各维均值、最近值、环比、峰值、达标度与强弱项。 */
    @GetMapping("/radar")
    public Map<String, Object> radar(HttpServletRequest http) {
        return stats.radar(uid(http));
    }

    /** 成长曲线：最近 limit 场的总分与六维时间序列，limit 夹取到 1~50。 */
    @GetMapping("/trend")
    public Map<String, Object> trend(@RequestParam(defaultValue = "12") int limit,
                                     HttpServletRequest http) {
        return stats.trend(uid(http), limit);
    }

    /** 弱项聚合：跨场次高频缺失考点、持续短板维度与针对性复习建议。 */
    @GetMapping("/weakness")
    public Map<String, Object> weakness(HttpServletRequest http) {
        return stats.weakness(uid(http));
    }

    /** 考点掌握度：BKT 简化模型按历次作答逐考点估算掌握概率，叠加遗忘衰减。 */
    @GetMapping("/mastery")
    public Map<String, Object> mastery(HttpServletRequest http) {
        return mastery.mastery(uid(http));
    }

    /** 目标达成预测：对历场总分做线性回归，结合目标分预测达标场次与日期。 */
    @GetMapping("/forecast")
    public Map<String, Object> forecast(HttpServletRequest http) {
        return mastery.forecast(uid(http));
    }
}
