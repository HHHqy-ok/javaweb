package com.mocklens.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.common.ApiException;
import com.mocklens.domain.AuditEntity;
import com.mocklens.domain.GoalEntity;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.repo.AuditRepository;
import com.mocklens.repo.GoalRepository;
import com.mocklens.repo.SessionRepository;
import com.mocklens.repo.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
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
    private final AuditService audit;
    private final GoalRepository goals;
    private final AuthService authService;
    private final SecureRandom random = new SecureRandom();
    private GoalService goalService;
    // v2.4：账号删除级联清理 + 学员漏洞视图
    private final com.mocklens.repo.TurnRepository turns;
    private final com.mocklens.repo.AuthTokenRepository tokens;
    private final com.mocklens.repo.MistakeRepository mistakes;
    private final com.mocklens.repo.NoteRepository notes;
    private final com.mocklens.repo.FeedbackRepository feedbacks;
    private final com.mocklens.repo.CheckinRepository checkins;
    private final com.mocklens.repo.LoopholeRepository loopholes;
    private final MasteryService masteryService;

    public AdminService(SessionRepository sessions, UserRepository users,
                        KnowledgeBaseService kb, ObjectMapper mapper,
                        AuditService audit, GoalRepository goals, AuthService authService,
                        com.mocklens.repo.TurnRepository turns,
                        com.mocklens.repo.AuthTokenRepository tokens,
                        com.mocklens.repo.MistakeRepository mistakes,
                        com.mocklens.repo.NoteRepository notes,
                        com.mocklens.repo.FeedbackRepository feedbacks,
                        com.mocklens.repo.CheckinRepository checkins,
                        com.mocklens.repo.LoopholeRepository loopholes,
                        MasteryService masteryService) {
        this.sessions = sessions;
        this.users = users;
        this.kb = kb;
        this.mapper = mapper;
        this.audit = audit;
        this.goals = goals;
        this.authService = authService;
        this.turns = turns;
        this.tokens = tokens;
        this.mistakes = mistakes;
        this.notes = notes;
        this.feedbacks = feedbacks;
        this.checkins = checkins;
        this.loopholes = loopholes;
        this.masteryService = masteryService;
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
        // 开了 3 天以上还没收卷的场次视为弃赛，不计入「进行中」（历史走查/放弃的场次不再虚增运行数）
        long now = System.currentTimeMillis();
        long abandoned = all.stream()
                .filter(s -> !"FINISHED".equals(s.getStatus()))
                .filter(s -> s.getStartedAt() < now - 3L * 24 * 60 * 60 * 1000)
                .count();
        out.put("runningCount", all.size() - finished.size() - abandoned);
        out.put("abandonedCount", abandoned);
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
            m.put("enabled", u.isEnabled());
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

    /* ============================================================
       v2.0 新增：账号治理 / 目标督办 / 审计 / CSV 导出
       ============================================================ */

    /** 停用或启用账号。不能操作自己，不能停用管理员（防锁死）。停用即时生效。 */
    @Transactional
    public Map<String, Object> setUserStatus(UserEntity caller, String id, boolean enabled) {
        requireAdmin(caller);
        UserEntity target = users.findById(id)
                .orElseThrow(() -> ApiException.notFound("账号不存在"));
        if (target.getId().equals(caller.getId())) {
            throw ApiException.badRequest("不能停用或启用自己的账号");
        }
        if ("admin".equals(target.getRole())) {
            throw ApiException.badRequest("管理员账号不允许停用");
        }
        target.setEnabled(enabled);
        users.save(target);
        audit.log(caller, enabled ? "USER_ENABLE" : "USER_DISABLE",
                target.getUsername(), enabled ? "启用账号" : "停用账号（登录与已有令牌即时失效）");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", target.getId());
        out.put("username", target.getUsername());
        out.put("enabled", target.isEnabled());
        out.put("message", enabled ? "账号已启用" : "账号已停用，该学员将无法登录");
        return out;
    }

    /** 管理员重置学员密码：生成 10 位临时密码，仅返回一次，由管理员线下转交。 */
    @Transactional
    public Map<String, Object> resetPassword(UserEntity caller, String id) {
        requireAdmin(caller);
        UserEntity target = users.findById(id)
                .orElseThrow(() -> ApiException.notFound("账号不存在"));
        if ("admin".equals(target.getRole())) {
            throw ApiException.badRequest("管理员账号不在此重置密码");
        }
        String raw = genTempPassword();
        authService.adminResetPassword(target, raw);
        audit.log(caller, "USER_RESET_PWD", target.getUsername(), "重置为临时密码（明文不落库不审计）");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("username", target.getUsername());
        out.put("tempPassword", raw);
        out.put("message", "密码已重置，请将临时密码转交给学员，其登录后可自行修改");
        return out;
    }

    /** 目标督办：给学员的某条训练目标下发提醒，学员端目标卡上展示。 */
    @Transactional
    public Map<String, Object> remindGoal(UserEntity caller, Long goalId, String message) {
        requireAdmin(caller);
        if (message == null || message.isBlank()) throw ApiException.badRequest("提醒内容不能为空");
        if (message.length() > 200) throw ApiException.badRequest("提醒最多 200 字");
        GoalEntity g = goals.findById(goalId)
                .orElseThrow(() -> ApiException.notFound("目标不存在"));
        g.setRemindMsg(message.trim());
        g.setRemindAt(System.currentTimeMillis());
        goals.save(g);
        String ownerNick = users.findById(g.getOwnerId()).map(UserEntity::getNickname).orElse("已注销");
        audit.log(caller, "GOAL_REMIND", ownerNick + " / " + posName(g.getPositionId()), message.trim());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", g.getId());
        out.put("remindMsg", g.getRemindMsg());
        out.put("remindAt", g.getRemindAt());
        out.put("message", "提醒已下发，学员将在其首页目标卡上看到");
        return out;
    }

    /** 场次明细导出 CSV（UTF-8 BOM，Excel 直接打开不乱码）。 */
    @Transactional(readOnly = true)
    public byte[] sessionsCsv(UserEntity caller, String bizFilter) {
        requireAdmin(caller);
        List<SessionEntity> rows = sessions.findAllByOrderByStartedAtDesc().stream()
                .filter(s -> "FINISHED".equals(s.getStatus()))
                .filter(s -> bizFilter == null || bizFilter.isBlank() || bizFilter.equals("all")
                        || bizFilter.equals(nz(s.getBizLine())))
                .toList();
        StringBuilder sb = new StringBuilder();
        sb.append("学员,岗位,业务线,来源,强度,总分,等级,结束时间\n");
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm");
        for (SessionEntity s : rows) {
            String nick = users.findById(s.getOwnerId()).map(UserEntity::getNickname).orElse("已注销");
            String ended = s.getEndedAt() == null ? "" : fmt.format(new java.util.Date(s.getEndedAt()));
            sb.append(csv(nick)).append(',')
              .append(csv(posName(s.getPositionId()))).append(',')
              .append(csv(bizName(nz(s.getBizLine())))).append(',')
              .append(csv(nz(s.getSource()))).append(',')
              .append(csv(nz(s.getLevel()))).append(',')
              .append(s.getTotal() == null ? "" : s.getTotal()).append(',')
              .append(csv(s.getGrade())).append(',')
              .append(csv(ended)).append('\n');
        }
        audit.log(caller, "CSV_EXPORT", "sessions", "导出场次明细 " + rows.size() + " 行");
        return withBom(sb.toString());
    }

    /** 用户列表导出 CSV。 */
    @Transactional(readOnly = true)
    public byte[] usersCsv(UserEntity caller) {
        requireAdmin(caller);
        List<UserEntity> allUsers = users.findAll();
        Map<String, List<SessionEntity>> byOwner = new LinkedHashMap<>();
        for (SessionEntity s : sessions.findAllByOrderByStartedAtDesc()) {
            if (s.getOwnerId() != null) byOwner.computeIfAbsent(s.getOwnerId(), k -> new ArrayList<>()).add(s);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("账号,昵称,角色,业务线,状态,注册时间,最近登录,完成场次,最高分,平均分\n");
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm");
        for (UserEntity u : allUsers) {
            List<SessionEntity> fin = byOwner.getOrDefault(u.getId(), List.of()).stream()
                    .filter(s -> "FINISHED".equals(s.getStatus())).toList();
            int best = 0, sum = 0;
            for (SessionEntity s : fin) {
                int t = s.getTotal() == null ? 0 : s.getTotal();
                sum += t;
                best = Math.max(best, t);
            }
            sb.append(csv(u.getUsername())).append(',')
              .append(csv(u.getNickname())).append(',')
              .append(csv("admin".equals(u.getRole()) ? "管理员" : "学员")).append(',')
              .append(csv(bizName(nz(u.getBizLine())))).append(',')
              .append(csv(u.isEnabled() ? "正常" : "已停用")).append(',')
              .append(csv(fmt.format(new java.util.Date(u.getCreatedAt())))).append(',')
              .append(csv(u.getLastLoginAt() == null ? "从未登录" : fmt.format(new java.util.Date(u.getLastLoginAt())))).append(',')
              .append(fin.size()).append(',')
              .append(best).append(',')
              .append(fin.isEmpty() ? 0 : Math.round(sum * 1f / fin.size())).append('\n');
        }
        audit.log(caller, "CSV_EXPORT", "users", "导出用户列表 " + allUsers.size() + " 行");
        return withBom(sb.toString());
    }

    private byte[] withBom(String csv) {
        byte[] body = csv.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] out = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, out, 0, bom.length);
        System.arraycopy(body, 0, out, bom.length, body.length);
        return out;
    }

    /** CSV 字段转义：含逗号/引号/换行时加引号。 */
    private static String csv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return '"' + v.replace("\"", "\"\"") + '"';
        }
        return v;
    }

    private String bizName(String id) {
        return switch (id) {
            case "campus" -> "校园实训";
            case "enterprise" -> "企业招聘";
            case "personal" -> "个人练习";
            default -> id;
        };
    }

    /** 临时密码：10 位，保证含大写、小写与数字。 */
    private String genTempPassword() {
        String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        String lower = "abcdefghijkmnpqrstuvwxyz";
        String digit = "23456789";
        String all = upper + lower + digit;
        StringBuilder sb = new StringBuilder();
        sb.append(upper.charAt(random.nextInt(upper.length())));
        sb.append(lower.charAt(random.nextInt(lower.length())));
        sb.append(digit.charAt(random.nextInt(digit.length())));
        for (int i = 0; i < 7; i++) sb.append(all.charAt(random.nextInt(all.length())));
        // 打乱顺序避免前三位固定
        List<Character> cs = new ArrayList<>();
        for (char c : sb.toString().toCharArray()) cs.add(c);
        Collections.shuffle(cs, random);
        StringBuilder out = new StringBuilder();
        for (char c : cs) out.append(c);
        return out.toString();
    }

    private void requireAdmin(UserEntity u) {
        if (u == null || !"admin".equals(u.getRole())) {
            throw ApiException.forbidden("仅管理员可查看跨学员汇总");
        }
    }

    private Map<String, Integer> bizDist(List<SessionEntity> rows) {
        // 场次本身没记业务线时，回退到归属账号的业务线（旧数据补口径，避免 unknown 泛滥）
        Map<String, String> ownerBiz = new HashMap<>();
        for (UserEntity u : users.findAll()) ownerBiz.put(u.getId(), nz(u.getBizLine()));
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Kb.BizLine b : kb.bizLines()) m.put(b.id(), 0);
        for (SessionEntity s : rows) {
            String k = s.getBizLine() == null || s.getBizLine().isBlank()
                    ? ownerBiz.getOrDefault(s.getOwnerId(), "unknown")
                    : s.getBizLine();
            m.merge(nz(k), 1, Integer::sum);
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
        // 存量场次没记来源字段的，按 manual 补口径（都是走正常开局流程创建的）
        Map<String, Integer> m = new LinkedHashMap<>();
        for (SessionEntity s : rows) {
            String src = s.getSource() == null || s.getSource().isBlank() ? "manual" : s.getSource();
            m.merge(src, 1, Integer::sum);
        }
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

    /* ============================================================
       v2.4 新增：账号删除（级联清理） / 学员漏洞视图
       ============================================================ */

    /** 删除学员账号并级联清理其全部数据（场次/逐轮/错题/目标/笔记/反馈/打卡/漏洞/令牌）。
     *  不能删自己，不能删管理员。删除即时生效，审计留痕。 */
    @Transactional
    public Map<String, Object> deleteUser(UserEntity caller, String id) {
        requireAdmin(caller);
        UserEntity target = users.findById(id)
                .orElseThrow(() -> ApiException.notFound("账号不存在"));
        if (target.getId().equals(caller.getId())) {
            throw ApiException.badRequest("不能删除自己的账号");
        }
        if ("admin".equals(target.getRole())) {
            throw ApiException.badRequest("管理员账号不允许删除");
        }
        // 逐轮记录挂在场次下，先按场次清理再删场次
        List<SessionEntity> owned = sessions.findByOwnerId(id);
        for (SessionEntity se : owned) {
            turns.deleteBySessionId(se.getId());
        }
        sessions.deleteAll(owned);
        mistakes.deleteByOwnerId(id);
        notes.deleteByOwnerId(id);
        goals.deleteByOwnerId(id);
        feedbacks.deleteByOwnerId(id);
        checkins.deleteByOwnerId(id);
        loopholes.deleteByOwnerId(id);
        tokens.deleteByUserId(id);
        String uname = target.getUsername();
        users.delete(target);
        audit.log(caller, "USER_DELETE", uname, "删除账号并级联清理全部训练数据（"
                + owned.size() + " 场次）");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("username", uname);
        out.put("removedSessions", owned.size());
        out.put("message", "账号已删除，其全部训练数据已级联清理");
        return out;
    }

    /** 学员漏洞生命周期视图：管理员查看某学员的漏洞档案（发现 → 盘问验证 → 修复）。
     *  状态判定口径与学员端 InterviewerService.loopholes 完全一致。 */
    @Transactional(readOnly = true)
    public Map<String, Object> userLoopholes(UserEntity caller, String id) {
        requireAdmin(caller);
        UserEntity target = users.findById(id)
                .orElseThrow(() -> ApiException.notFound("账号不存在"));
        Map<String, Integer> masteryMap = new LinkedHashMap<>();
        try {
            Object mst = masteryService.mastery(id);
            if (mst instanceof Map<?, ?> mm && mm.get("tags") instanceof List<?> rows) {
                for (Object o : rows) {
                    if (o instanceof Map<?, ?> r && r.get("tag") != null) {
                        masteryMap.put(String.valueOf(r.get("tag")), ((Number) r.get("mastery")).intValue());
                    }
                }
            }
        } catch (Exception ignored) {
            // 掌握度缺失只影响修复判定，不影响列表
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (com.mocklens.domain.LoopholeEntity lp : loopholes.findByOwnerIdOrderByFoundAtDesc(id)) {
            Integer m = masteryMap.get(lp.getTag());
            boolean fixed = lp.isResolved() || lp.getProbedCount() >= 2 || (m != null && m >= 60);
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("tag", lp.getTag());
            it.put("q", lp.getQuestionText());
            it.put("pos", lp.getPos());
            it.put("foundAt", lp.getFoundAt());
            it.put("probedCount", lp.getProbedCount());
            it.put("missedCount", lp.getMissedCount());
            it.put("mastery", m);
            it.put("status", fixed ? "已修复"
                    : lp.getProbedCount() > 0 ? "盘问验证中" : "待盘问验证");
            items.add(it);
        }
        long open = items.stream().filter(i -> !"已修复".equals(i.get("status"))).count();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", target.getUsername());
        out.put("nickname", target.getNickname());
        out.put("items", items);
        out.put("total", items.size());
        out.put("open", open);
        return out;
    }
}
