package com.mocklens.web;

import com.mocklens.service.CheckinService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 每日打卡接口。 */
@RestController
@RequestMapping("/api/checkins")
public class CheckinController {

    private final CheckinService checkins;

    public CheckinController(CheckinService checkins) {
        this.checkins = checkins;
    }

    /** 打卡当天（重复打卡幂等返回）。 */
    @PostMapping
    public Map<String, Object> checkin(HttpServletRequest http) {
        return checkins.checkin(uid(http));
    }

    /** 打卡状态与连续天数。 */
    @GetMapping
    public Map<String, Object> status(HttpServletRequest http) {
        return checkins.status(uid(http));
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }
}
