package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.domain.GoalEntity;
import com.mocklens.domain.SessionEntity;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.repo.GoalRepository;
import com.mocklens.repo.SessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 训练目标：学员为岗位定目标分与目标场次，进度从已完成场次实时计算。
 * 同岗位重复设置视为修改目标，而不是新建。
 */
@Service
public class GoalService {

    private final GoalRepository goals;
    private final SessionRepository sessions;
    private final KnowledgeBaseService kb;

    public GoalService(GoalRepository goals, SessionRepository sessions, KnowledgeBaseService kb) {
        this.goals = goals;
        this.sessions = sessions;
        this.kb = kb;
    }

    /** 创建或更新目标（同岗位覆盖）。 */
    @Transactional
    public Map<String, Object> save(String uid, String positionId, Integer targetScore,
                                    Integer targetSessions, Integer deadlineDays) {
        if (positionId == null || positionId.isBlank() || "all".equals(positionId)) {
            throw ApiException.badRequest("请先选择目标岗位");
        }
        KbPositionCheck(positionId);
        int score = clamp(targetScore == null ? 80 : targetScore, 1, 100);
        int count = clamp(targetSessions == null ? 5 : targetSessions, 1, 50);
        GoalEntity g = goals.findByOwnerIdAndPositionId(uid, positionId).orElseGet(() -> {
            GoalEntity n = new GoalEntity();
            n.setOwnerId(uid);
            n.setPositionId(positionId);
            n.setCreatedAt(System.currentTimeMillis());
            return n;
        });
        g.setTargetScore(score);
        g.setTargetSessions(count);
        g.setDeadlineDays(deadlineDays == null ? null : clamp(deadlineDays, 1, 365));
        goals.save(g);
        return view(g, computeStats(uid, positionId));
    }

    /** 我的目标列表（带实时进度）。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String uid) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (GoalEntity g : goals.findByOwnerIdOrderByCreatedAtDesc(uid)) {
            out.add(view(g, computeStats(uid, g.getPositionId())));
        }
        return out;
    }

    /** 总进度：所有目标的完成情况聚合，首页打卡卡片旁直接用。 */
    @Transactional(readOnly = true)
    public Map<String, Object> progress(String uid) {
        List<Map<String, Object>> all = list(uid);
        int total = all.size();
        int achieved = 0;
        int sessionPctSum = 0;
        for (Map<String, Object> g : all) {
            if (Boolean.TRUE.equals(g.get("achieved"))) achieved++;
            sessionPctSum += ((Number) g.get("sessionsPct")).intValue();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("goals", total);
        out.put("achieved", achieved);
        out.put("avgSessionsPct", total == 0 ? 0 : sessionPctSum / total);
        return out;
    }

    @Transactional
    public void delete(String uid, Long id) {
        GoalEntity g = goals.findById(id).orElseThrow(() -> ApiException.notFound("目标不存在"));
        if (!g.getOwnerId().equals(uid)) throw ApiException.forbidden("只能删除自己的目标");
        goals.delete(g);
    }

    /** 管理员：全部学员的目标与达成情况。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAll(String admin, java.util.function.Function<String, String> nicknameOf) {
        requireRole(admin);
        List<Map<String, Object>> out = new ArrayList<>();
        for (GoalEntity g : goals.findAllByOrderByCreatedAtDesc()) {
            Map<String, Object> m = view(g, computeStats(g.getOwnerId(), g.getPositionId()));
            m.put("ownerNickname", nicknameOf.apply(g.getOwnerId()));
            out.add(m);
        }
        return out;
    }

    private void requireRole(String uid) {
        if (uid == null || uid.isBlank()) throw ApiException.unauthorized("请先登录");
    }

    private void KbPositionCheck(String positionId) {
        if (kb.position(positionId).isEmpty()) throw ApiException.badRequest("未知岗位：" + positionId);
    }

    /** 从本人已完成场次中统计该岗位的场次/最高分/平均分。 */
    private Map<String, Integer> computeStats(String uid, String positionId) {
        int count = 0;
        int best = 0;
        int sum = 0;
        for (SessionEntity s : sessions.findByOwnerIdAndStatusOrderByStartedAtDesc(uid, "FINISHED")) {
            if (!positionId.equals(s.getPositionId()) || s.getTotal() == null) continue;
            count++;
            best = Math.max(best, s.getTotal());
            sum += s.getTotal();
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("sessions", count);
        out.put("best", best);
        out.put("avg", count == 0 ? 0 : Math.round((float) sum / count));
        return out;
    }

    private Map<String, Object> view(GoalEntity g, Map<String, Integer> stats) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", g.getId());
        m.put("positionId", g.getPositionId());
        m.put("positionName", kb.position(g.getPositionId()).map(p -> p.name()).orElse(g.getPositionId()));
        m.put("targetScore", g.getTargetScore());
        m.put("targetSessions", g.getTargetSessions());
        m.put("deadlineDays", g.getDeadlineDays());
        m.put("createdAt", g.getCreatedAt());
        m.put("remindMsg", g.getRemindMsg());
        m.put("remindAt", g.getRemindAt());
        m.put("sessions", stats.get("sessions"));
        m.put("best", stats.get("best"));
        m.put("avg", stats.get("avg"));
        int sessionsPct = Math.min(100, stats.get("sessions") * 100 / Math.max(1, g.getTargetSessions()));
        int scorePct = Math.min(100, stats.get("best") * 100 / Math.max(1, g.getTargetScore()));
        m.put("sessionsPct", sessionsPct);
        m.put("scorePct", scorePct);
        m.put("achieved", sessionsPct >= 100 && scorePct >= 100);
        return m;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
