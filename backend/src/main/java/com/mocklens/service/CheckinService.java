package com.mocklens.service;

import com.mocklens.domain.CheckinEntity;
import com.mocklens.repo.CheckinRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 每日打卡：一人一天一条，算连续学习天数。 */
@Service
public class CheckinService {

    private final CheckinRepository checkins;

    public CheckinService(CheckinRepository checkins) {
        this.checkins = checkins;
    }

    @Transactional
    public Map<String, Object> checkin(String uid) {
        String today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString();
        boolean already = checkins.findByOwnerIdAndDay(uid, today).isPresent();
        if (!already) {
            CheckinEntity c = new CheckinEntity();
            c.setOwnerId(uid);
            c.setDay(today);
            c.setCreatedAt(System.currentTimeMillis());
            checkins.save(c);
        }
        // checkedToday 是「当前状态」（打卡后恒为 true）；already 是「本次调用前是否已打过」，前端用它提示重复打卡
        Map<String, Object> out = out(uid, today, true);
        out.put("already", already);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> status(String uid) {
        String today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString();
        return out(uid, today, checkins.findByOwnerIdAndDay(uid, today).isPresent());
    }

    private Map<String, Object> out(String uid, String today, boolean checkedToday) {
        List<CheckinEntity> rows = checkins.findTop60ByOwnerIdOrderByDayDesc(uid);
        // 连续天数：从今天（或昨天）往回数
        int streak = 0;
        LocalDate cur = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        if (!checkedToday) cur = cur.minusDays(1);
        java.util.Set<String> days = new java.util.HashSet<>();
        for (CheckinEntity c : rows) days.add(c.getDay());
        while (days.contains(cur.toString())) {
            streak++;
            cur = cur.minusDays(1);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today);
        out.put("checkedToday", checkedToday);
        out.put("streak", streak);
        out.put("total", rows.size());
        List<String> recent = new ArrayList<>();
        for (CheckinEntity c : rows) recent.add(c.getDay());
        out.put("days", recent);
        return out;
    }
}
