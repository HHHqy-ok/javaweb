package com.mocklens.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.common.ApiException;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.repo.SessionRepository;
import com.mocklens.repo.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 管理员视角的跨学员汇总。
 * <p>
 * 与 StatsService 的口径完全一致：只读复用已固化的 total / dimsJson / reportJson，
 * 不重新算分、不改评分规则。普通用户在控制器层就被拒绝，这里也做二次校验兜底。
 */
@Service
public class AdminService {

    private static final String[] DIM_KEYS = {"tech", "depth", "logic", "expr", "comm", "match"};

    private final SessionRepository sessions;
    private final UserRepository users;
    private final KnowledgeBaseService kb;
    private final ObjectMapper mapper;
    private GoalService goalService;

    public AdminService(SessionRepository sessions, UserRepository users,
                        KnowledgeBaseService kb, ObjectMapper mapper) {
        this.sessions = sessions;
        this.users = users;
        this.kb = kb;
        this.mapper = mapper;
    }

    /** 注入 GoalService（避免与 GoalService 依赖本类的循环，用 setter）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void injectGoalService(GoalService gs) { this.goalService = gs; }

    @Transactional(readOnly = true)
    public Map<String, Object> overview(UserEntity caller, String bizFilter) {
        requireAdmin(caller);
        List<UserEntity> allUsers = users.findAll();
        List<SessionEntity> all = sessions.findAllByOrderByStartedAtDesc();
        List<SessionEntity> finished = all.stream()
                .filter(s -> "FINISHED".equals(s.getStatus()))
                .filter(s -> bizFilter == null || bizFilter.isBlank() || bizFilter.equals("all")
                        || bizFilter.equals(nz(s.getBizLine())))
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scope", bizFilter == null || bizFilter.isBlank() ? "all" : bizFilter);
        out.put("userCount", allUsers.size());
        out.put("adminCount", allUsers.stream().filter(u -> "admin".equals(u.getRole())).count());
        out.put("sessionCount", all.size());
        out.put("finishedCount", finished.size());
        out.put("runningCount", all.size() - finished.size());
        out.put("bizDist", bizDist(all));
        out.put("posDist", posDist(finished));
        out.put("sourceDist", sourceDist(finished));
        out.put("avgTotal", avgTotal(finished));
        out.put("gradeDist", gradeDist(finished));
        out.put("avgDims", avgDims(finished));
        out.put("topLearners", topLearners(finished, allUsers));
        out.put("activeDays", activeDays(finished));
        out.put("recent7", finished.stream()
                .filter(s -> s.getEndedAt() != null
                        && s.getEndedAt() >= System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
                .count());
        out.put("bizLines", kb.bizLines());
        out.put("generatedAt", System.currentTimeMillis());
        return out;
    }

    /** 明细：管理员可按业务线查看已完成的场次，字段与训练档案一致，便于现场对账。 */
    @Transactional(readOnly = true)
    public Map<String, Object> sessions(UserEntity caller, String bizFilter, int limit) {        requireAdmin(caller);
        int n = Math.max(1, Math.min(100, limit));
        List<SessionEntity> rows = sessions.findAllByOrderByStartedAtDesc().stream()
                .filter(s -> "FINISHED".equals(s.getStatus()))
                .filter(s -> bizFilter == null || bizFilter.isBlank() || bizFilter.equals("all")
                        || bizFilter.equals(nz(s.getBizLine())))
                .limit(n).toList();
        List<Map<String, Object>> items = new ArrayList<>();
        for (SessionEntity s : rows) {
            String nick = users.findById(s.getOwnerId())
                    .map(UserEntity::getNickname).orElse("已注销");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("owner", s.getOwnerId());
            m.put("nickname", nick);
            m.put("positionId", s.getPositionId());
            m.put("positionName", posName(s.getPositionId()));
            m.put("bizLine", nz(s.getBizLine()));
            m.put("source", nz(s.getSource()));
            m.put("level", s.getLevel());
            m.put("total", s.getTotal());
            m.put("grade", s.getGrade());
            m.put("endedAt", s.getEndedAt());
            items.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", items.size());
        return out;
    }

    /** 单场报告的只读下钻：复用 finish 时固化的 reportJson，不重新算分、不改口径。 */
    @Transactional(readOnly = true)
    public Map<String, Object> sessionDetail(UserEntity caller, String id) {
        requireAdmin(caller);
        SessionEntity s = sessions.findById(id)
                .orElseThrow(() -> ApiException.notFound("场次不存在：" + id));
        String nick = users.findById(s.getOwnerId())
                .map(UserEntity::getNickname).orElse("已注销");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("nickname", nick);
        m.put("positionId", s.getPositionId());
        m.put("positionName", posName(s.getPositionId()));
        m.put("bizLine", nz(s.getBizLine()));
        m.put("source", nz(s.getSource()));
        m.put("level", s.getLevel());
        m.put("mode", nz(s.getMode()));
        m.put("status", s.getStatus());
        m.put("questionCount", s.getQuestionCount());
        m.put("startedAt", s.getStartedAt());
        m.put("endedAt", s.getEndedAt());
        m.put("total", s.getTotal());
        m.put("grade", s.getGrade());
        // 报告正文：dims / dimRank / highlights / weak / evidence 等固化字段
        if (s.getReportJson() != null && !s.getReportJson().isBlank()) {
            try {
                m.put("report", mapper.readValue(s.getReportJson(), Map.class));
            } catch (Exception e) {
                m.put("report", null);
            }
        } else {
            m.put("report", null);
        }
        return m;
    }

    /** 用户管理：管理员查看全部账号及其训练概况，支撑多用户运营。 */
    @Transactional(readOnly = true)
    public Map<String, Object> users(UserEntity caller) {
        requireAdmin(caller);
        List<UserEntity> allUsers = users.findAll();
        List<SessionEntity> all = sessions.findAllByOrderByStartedAtDesc();
        Map<String, List<SessionEntity>> byOwner = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            if (s.getOwnerId() != null) byOwner.computeIfAbsent(s.getOwnerId(), k -> new ArrayList<>()).add(s);
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (UserEntity u : allUsers) {
            List<SessionEntity> mine = byOwner.getOrDefault(u.getId(), List.of());
            List<SessionEntity> fin = mine.stream().filter(s -> "FINISHED".equals(s.getStatus())).toList();
            int best = 0, sum = 0;
            for (SessionEntity s : fin) {
                int t = s.getTotal() == null ? 0 : s.getTotal();
                sum += t;
                best = Math.max(best, t);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("username", u.getUsername());
            m.put("nickname", u.getNickname());
            m.put("role", nz(u.getRole()));
            m.put("bizLine", nz(u.getBizLine()));
            m.put("createdAt", u.getCreatedAt());
            m.put("lastLoginAt", u.getLastLoginAt());
            m.put("sessionCount", fin.size());
            m.put("best", best);
            m.put("avg", fin.isEmpty() ? 0 : Math.round(sum * 1f / fin.size()));
            items.add(m);
        }
        // 练得多的排前面，空账号垫底
        items.sort((a, b) -> Integer.compare((int) b.get("sessionCount"), (int) a.get("sessionCount")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", items.size());
        out.put("adminCount", allUsers.stream().filter(u -> "admin".equals(u.getRole())).count());
        out.put("generatedAt", System.currentTimeMillis());
        return out;
    }

    private void requireAdmin(UserEntity u) {
        if (u == null || !"admin".equals(u.getRole())) {
            throw ApiException.forbidden("仅管理员可查看跨学员汇总");
        }
    }

    private Map<String, Integer> bizDist(List<SessionEntity> rows) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Kb.BizLine b : kb.bizLines()) m.put(b.id(), 0);
        for (SessionEntity s : rows) {
            String k = nz(s.getBizLine());
            m.merge(k, 1, Integer::sum);
        }
        return m;
    }

    private Map<String, Integer> posDist(List<SessionEntity> rows) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (SessionEntity s : rows) {
            String k = posName(s.getPositionId());
            m.merge(k, 1, Integer::sum);
        }
        return sortDesc(m);
    }

    private Map<String, Integer> sourceDist(List<SessionEntity> rows) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (SessionEntity s : rows) m.merge(nz(s.getSource()), 1, Integer::sum);
        return sortDesc(m);
    }

    private Map<String, Integer> gradeDist(List<SessionEntity> rows) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (SessionEntity s : rows) if (s.getGrade() != null) m.merge(s.getGrade(), 1, Integer::sum);
        return m;
    }

    private int avgTotal(List<SessionEntity> rows) {
        if (rows.isEmpty()) return 0;
        long sum = 0; int n = 0;
        for (SessionEntity s : rows) if (s.getTotal() != null) { sum += s.getTotal(); n++; }
        return n == 0 ? 0 : (int) Math.round((double) sum / n);
    }

    private Map<String, Integer> avgDims(List<SessionEntity> rows) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String key : DIM_KEYS) {
            long sum = 0; int n = 0;
            for (SessionEntity s : rows) {
                Integer v = dim(s, key);
                if (v != null) { sum += v; n++; }
            }
            out.put(key, n == 0 ? 0 : (int) Math.round((double) sum / n));
        }
        return out;
    }

    private List<Map<String, Object>> topLearners(List<SessionEntity> rows, List<UserEntity> allUsers) {
        Map<String, List<SessionEntity>> byOwner = new LinkedHashMap<>();
        for (SessionEntity s : rows) byOwner.computeIfAbsent(s.getOwnerId(), k -> new ArrayList<>()).add(s);
        record Row(String owner, String nick, int count, int avg) {}
        List<Row> ranked = new ArrayList<>();
        for (Map.Entry<String, List<SessionEntity>> e : byOwner.entrySet()) {
            String nick = allUsers.stream().filter(u -> u.getId().equals(e.getKey()))
                    .map(UserEntity::getNickname).findFirst().orElse("已注销");
            int sum = 0, n = 0;
            for (SessionEntity s : e.getValue()) if (s.getTotal() != null) { sum += s.getTotal(); n++; }
            ranked.add(new Row(e.getKey(), nick, e.getValue().size(), n == 0 ? 0 : (int) Math.round((double) sum / n)));
        }
        ranked.sort(Comparator.comparingInt(Row::count).reversed().thenComparing(Comparator.comparingInt(Row::avg).reversed()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Row r : ranked.subList(0, Math.min(8, ranked.size()))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("owner", r.owner()); m.put("nickname", r.nick());
            m.put("count", r.count()); m.put("avg", r.avg());
            out.add(m);
        }
        return out;
    }

    private long activeDays(List<SessionEntity> rows) {
        Set<String> days = new HashSet<>();
        for (SessionEntity s : rows) {
            long t = s.getEndedAt() == null ? s.getStartedAt() : s.getEndedAt();
            days.add(new java.text.SimpleDateFormat("yyyy-MM-dd")
                    .format(new java.util.Date(t)));
        }
        return days.size();
    }

    private Integer dim(SessionEntity s, String key) {
        if (s.getDimsJson() == null || s.getDimsJson().isBlank()) return null;
        try {
            JsonNode n = mapper.readTree(s.getDimsJson());
            JsonNode v = n.get(key);
            return v == null ? null : v.asInt();
        } catch (Exception e) { return null; }
    }

    private String posName(String id) {
        return kb.position(id).map(Kb.Position::name).orElse(id == null ? "未知" : id);
    }

    private String nz(String s) { return s == null || s.isBlank() ? "unknown" : s; }

    private Map<String, Integer> sortDesc(Map<String, Integer> m) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(m.entrySet());
        list.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : list) out.put(e.getKey(), e.getValue());
        return out;
    }
    /* ============================================================
       v1.9 新增：维度分布与全员目标
       ============================================================ */

    /** 六维跨学员分布：均分之外给出低/中/高三档人数，运营据此定位普遍弱项。 */
    @Transactional(readOnly = true)
    public Map<String, Object> dimBreakdown(UserEntity caller) {
        requireAdmin(caller);
        List<SessionEntity> finished = sessions.findAllByOrderByStartedAtDesc().stream()
                .filter(s -> "FINISHED".equals(s.getStatus()))
                .toList();
        Map<String, List<Integer>> perDim = new LinkedHashMap<>();
        for (SessionEntity s : finished) {
            try {
                Map<String, Object> dims = mapper.readValue(s.getDimsJson() == null ? "{}" : s.getDimsJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                for (String k : DIM_KEYS) {
                    Object v = dims.get(k);
                    if (v instanceof Number n) {
                        perDim.computeIfAbsent(k, x -> new ArrayList<>()).add(n.intValue());
                    }
                }
            } catch (Exception ignored) {
                /* 单场 dimsJson 损坏不阻塞整体统计 */
            }
        }
        List<Map<String, Object>> dims = new ArrayList<>();
        for (String k : DIM_KEYS) {
            List<Integer> vs = perDim.getOrDefault(k, List.of());
            int avg = vs.isEmpty() ? 0 : (int) Math.round(vs.stream().mapToInt(Integer::intValue).average().orElse(0));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", k);
            m.put("avg", avg);
            m.put("sample", vs.size());
            m.put("low", vs.stream().filter(v -> v < 50).count());
            m.put("mid", vs.stream().filter(v -> v >= 50 && v < 75).count());
            m.put("high", vs.stream().filter(v -> v >= 75).count());
            dims.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dims", dims);
        out.put("sessions", finished.size());
        return out;
    }

    /** 全员训练目标：目标与达成进度一起看，运营据此判断学员是否需要辅导。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> allGoals(UserEntity caller) {
        requireAdmin(caller);
        return goalService.listAll(caller.getId(), id -> users.findById(id)
                .map(UserEntity::getNickname).orElse("已注销"));
    }
}
