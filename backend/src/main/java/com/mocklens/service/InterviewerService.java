package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 面试官视角模式：让用户当面试官，盘问一位「有缺陷的 AI 候选人」。
 *
 * 反向引擎：常规模式里这些 points 是评分依据（用户答没答到）；
 * 这里把同一套考点反过来——候选人开局只说出一小部分浅层要点，
 * 把其余考点「藏着」，用户必须通过追问（关键词命中）把它们挖出来。
 * 挖出多少、用什么问法挖，就是「提问质量分」的依据。
 *
 * 纯规则生成，不依赖 LLM：离线可演示、结果可复现、考点泄露完全可控。
 */
@Service
public class InterviewerService {

    private final KnowledgeBaseService kb;
    private final SecureRandom random = new SecureRandom();

    /** 面试官会话是训练场不是正式考试，存内存即可；绑定 ownerId 防串用。 */
    private final Map<String, IvSession> sessions = new ConcurrentHashMap<>();

    /** 会话数上限：超出后淘汰最早的，防内存膨胀。 */
    private static final int MAX_SESSIONS = 500;

    public InterviewerService(KnowledgeBaseService kb) {
        this.kb = kb;
    }

    /* ============================================================
       对外 API
       ============================================================ */

    /** 开局：选 N 道题，每题生成一位只说了浅层考点的候选人。 */
    public Map<String, Object> start(String uid, String positionId, int qCount) {
        if (uid == null || uid.isBlank()) throw ApiException.unauthorized("请先登录");
        List<Kb.Question> pool = pickPool(positionId, qCount);
        if (pool.isEmpty()) throw ApiException.badRequest("该岗位暂无题目，换个岗位试试");

        IvSession s = new IvSession();
        s.id = "iv" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString(random.nextInt(1296), 36);
        s.ownerId = uid;
        s.posId = positionId == null || positionId.isBlank() ? "all" : positionId;
        Kb.Position pos = s.posId.equals("all") ? null : kb.position(s.posId).orElse(null);
        s.posName = pos == null ? "跨岗位" : pos.name();

        for (Kb.Question q : pool) s.questions.add(IvQuestion.open(q, random));
        if (sessions.size() >= MAX_SESSIONS) {
            sessions.keySet().stream().findFirst().ifPresent(sessions::remove);
        }
        sessions.put(s.id, s);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", s.id);
        out.put("position", s.posName);
        out.put("questionCount", s.questions.size());
        out.put("qIndex", 0);
        out.put("intro", "你现在是面试官。下面这位候选人只准备了一半——"
                + "每个回答都藏着没说到的考点，用你的问题把它们挖出来。");
        out.put("question", s.cur().view());
        return out;
    }

    /** 用户（面试官）提问：命中隐藏考点的关键词就「逼」候选人说出来。 */
    public Map<String, Object> ask(String uid, String sessionId, String question) {
        IvSession s = own(uid, sessionId);
        IvQuestion q = s.cur();
        if (q == null) throw ApiException.badRequest("本场已完成，请调用 finish 查看提问质量报告");
        if (question == null || question.isBlank()) throw ApiException.badRequest("问题不能为空");

        IvQuestion.Round r = q.ask(question);
        s.turnCount++;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("qIndex", s.qIndex);
        out.put("reply", r.reply);
        out.put("hitTags", r.hitTags);
        out.put("hitNew", r.hitTags.size());
        out.put("hiddenLeft", q.hiddenTags.size());
        out.put("quality", r.quality);
        out.put("tip", r.tip);
        out.put("finished", false);
        // 当前题的隐藏考点全被挖完，自动进入下一题
        if (q.hiddenTags.isEmpty()) {
            IvQuestion next = s.next();
            if (next != null) {
                out.put("nextQuestion", next.view());
                out.put("advanced", true);
            } else {
                out.put("advanced", false);
            }
        }
        return out;
    }

    /** 主动换下一题（当前题没挖完也允许，换题视为放弃剩余隐藏考点）。 */
    public Map<String, Object> next(String uid, String sessionId) {
        IvSession s = own(uid, sessionId);
        IvQuestion next = s.next();
        Map<String, Object> out = new LinkedHashMap<>();
        if (next == null) {
            out.put("finished", true);
            out.put("report", finish(uid, sessionId));
        } else {
            out.put("finished", false);
            out.put("qIndex", s.qIndex);
            out.put("question", next.view());
        }
        return out;
    }

    /** 收卷：按挖掘率、问法结构、重复度合成提问质量分与逐题复盘。 */
    public Map<String, Object> finish(String uid, String sessionId) {
        IvSession s = own(uid, sessionId);

        int hiddenTotal = 0;
        int uncoveredTotal = 0;
        int structRounds = 0;
        int repeatRounds = 0;
        int roundCount = 0;
        List<Map<String, Object>> perQ = new ArrayList<>();
        for (IvQuestion q : s.questions) {
            hiddenTotal += q.hiddenAtOpen;
            uncoveredTotal += q.hiddenTags.size();
            roundCount += q.rounds.size();
            structRounds += q.rounds.stream().filter(r -> r.structured).count();
            repeatRounds += q.rounds.stream().filter(r -> r.repeated).count();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("q", q.qText);
            m.put("asked", q.rounds.size());
            m.put("hidden", q.hiddenAtOpen);
            m.put("dug", q.hiddenAtOpen - q.hiddenTags.size());
            m.put("missed", new ArrayList<>(q.hiddenTags));
            m.put("dugTags", new ArrayList<>(q.dugTags));
            perQ.add(m);
        }

        double digRate = hiddenTotal == 0 ? 0 : (double) (hiddenTotal - uncoveredTotal) / hiddenTotal;
        double structRate = roundCount == 0 ? 0 : (double) structRounds / roundCount;
        int repeatPenalty = Math.min(15, repeatRounds * 5);
        int score = clamp((int) Math.round(45 + 40 * digRate + 15 * structRate) - repeatPenalty);
        String grade = score >= 90 ? "S" : score >= 78 ? "A" : score >= 62 ? "B" : score >= 45 ? "C" : "D";

        List<String> advice = new ArrayList<>();
        if (digRate < 0.5) advice.add("一半以上的隐藏考点没挖出来：别只问「是什么」，多问「为什么这么设计、边界在哪、代价是什么」。");
        if (structRate < 0.4) advice.add("问法偏随口：带上「对比一下 / 举个例子 / 数字化」这类结构词，候选人的回答质量会立刻显形。");
        if (repeatPenalty > 0) advice.add("有 " + repeatRounds + " 次和上一问几乎重复的问题——真实面试里连续重复会显得没听对方在说什么。");
        if (advice.isEmpty()) advice.add("追问的结构和深度都到位了：你已经具备真实面试官的盘问手感。");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("score", score);
        out.put("grade", grade);
        out.put("digRate", Math.round(digRate * 100));
        out.put("structRate", Math.round(structRate * 100));
        out.put("rounds", roundCount);
        out.put("repeated", repeatRounds);
        out.put("questions", perQ);
        out.put("advice", advice);
        out.put("posName", s.posName);
        return out;
    }

    /* ============================================================
       会话与题目状态
       ============================================================ */

    private IvSession own(String uid, String sessionId) {
        if (uid == null || uid.isBlank()) throw ApiException.unauthorized("请先登录");
        IvSession s = sessions.get(sessionId);
        if (s == null) throw ApiException.notFound("面试官会话不存在或已过期");
        if (!s.ownerId.equals(uid)) throw ApiException.forbidden("只能查看自己的面试官会话");
        return s;
    }

    /** 组卷：指定岗位取该岗位题，all/未知岗位跨岗位随机。 */
    private List<Kb.Question> pickPool(String positionId, Integer qCount) {
        int n = Math.max(1, Math.min(5, qCount == null ? 3 : qCount));
        List<Kb.Question> pool;
        if (positionId == null || positionId.isBlank() || "all".equals(positionId)) {
            pool = new ArrayList<>();
            for (Kb.Position p : kb.positions()) pool.addAll(kb.questions(p.id()));
        } else {
            pool = new ArrayList<>(kb.questions(positionId));
            if (pool.isEmpty()) {
                // 未知岗位退化为跨岗位，避免接口直接失败
                for (Kb.Position p : kb.positions()) pool.addAll(kb.questions(p.id()));
            }
        }
        List<Kb.Question> shuffled = new ArrayList<>(pool);
        java.util.Collections.shuffle(shuffled, random);
        return shuffled.subList(0, Math.min(n, shuffled.size()));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(100, v));
    }

    /** 一道题的一位候选人：开局只 leak 一部分考点，其余藏着等追问。 */
    static final class IvQuestion {
        String qid;
        String qText;
        List<Kb.Point> allPoints;
        /** 开局就说出来的考点 tag（候选人「会的」）。 */
        final Set<String> leakedTags = new HashSet<>();
        /** 仍然藏着的考点 tag。 */
        final Set<String> hiddenTags = new HashSet<>();
        /** 通过追问挖出来的考点 tag。 */
        final Set<String> dugTags = new HashSet<>();
        int hiddenAtOpen;
        final List<Round> rounds = new ArrayList<>();

        static IvQuestion open(Kb.Question q, SecureRandom random) {
            IvQuestion iq = new IvQuestion();
            iq.qid = q.id();
            iq.qText = q.q();
            iq.allPoints = q.points() == null ? List.of() : q.points();
            // 候选人开局只说得分最低的那部分（最多 40%）：要点 w 越大越核心，越可能被藏着
            List<Kb.Point> sorted = new ArrayList<>(iq.allPoints);
            sorted.sort(Comparator.comparingInt(p -> p.w()));
            int leakN = Math.max(1, (int) Math.round(sorted.size() * 0.4));
            for (int i = 0; i < Math.min(leakN, sorted.size()); i++) iq.leakedTags.add(sorted.get(i).tag());
            for (Kb.Point p : iq.allPoints) {
                if (!iq.leakedTags.contains(p.tag())) iq.hiddenTags.add(p.tag());
            }
            iq.hiddenAtOpen = iq.hiddenTags.size();
            return iq;
        }

        Map<String, Object> view() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("qid", qid);
            m.put("q", qText);
            m.put("answer", openingAnswer());
            return m;
        }

        /** 开局回答：把 leak 的考点用「浅而飘」的话说出来，不碰隐藏考点。 */
        String openingAnswer() {
            StringBuilder sb = new StringBuilder();
            sb.append("嗯……这道题我大致了解。");
            int i = 1;
            for (String tag : leakedTags) {
                sb.append("第").append(i++).append("，我的经验是").append(tag).append("，具体就是按常规做法来就行。");
            }
            sb.append("其他的应该问题不大。");
            return sb.toString();
        }

        Round ask(String question) {
            Round r = new Round();
            r.ask = question.trim();
            r.structured = STRUCTURE_WORDS.stream().anyMatch(r.ask::contains);
            r.normalized = r.ask.replaceAll("[，。？?!！\\s]", "").toLowerCase();

            // 命中检测：问题文本包含隐藏考点的任一关键词或考点 tag 本身
            List<String> hits = new ArrayList<>();
            for (Kb.Point p : allPoints) {
                if (!hiddenTags.contains(p.tag())) continue;
                boolean hit = r.normalized.contains(p.tag().replaceAll("[，。？?!！\\s]", "").toLowerCase());
                if (!hit && p.kw() != null) {
                    hit = p.kw().stream().anyMatch(k -> k != null && !k.isBlank()
                            && r.normalized.contains(k.replaceAll("[，。？?!！\\s]", "").toLowerCase()));
                }
                if (hit) hits.add(p.tag());
            }

            for (String tag : hits) {
                hiddenTags.remove(tag);
                dugTags.add(tag);
            }
            r.hitTags = hits;
            r.reply = reply(hits);
            boolean repeat = lastAsk != null && lastAsk.equals(r.normalized);
            r.repeated = repeat;
            r.quality = clamp(55 + 12 * hits.size() + (r.structured ? 8 : 0) - (repeat ? 10 : 0));
            r.tip = tip(hits, r.structured, repeat, hiddenTags.size());
            rounds.add(r);
            lastAsk = r.normalized;
            return r;
        }

        private String lastAsk = null;

        /** 候选人回应：命中就「想起来」补充该考点；没命中就打太极。 */
        private String reply(List<String> hits) {
            if (hits.isEmpty()) {
                return DEFLECT.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(DEFLECT.size()));
            }
            StringBuilder sb = new StringBuilder("哦，你这么一问我想起来了——");
            for (String tag : hits) {
                sb.append("「").append(tag).append("」。");
            }
            sb.append("这块我确实该说到的。");
            return sb.toString();
        }

        private String tip(List<String> hits, boolean structured, boolean repeat, int left) {
            if (repeat) return "这一问和上一问几乎一样——先听清候选人的回答，再决定往哪压。";
            if (!hits.isEmpty() && left == 0) return "漂亮，这题的要点全被你问出来了。";
            if (!hits.isEmpty()) return "问出了「" + hits.get(0) + "」。候选人手里还藏着 " + left + " 个要点。";
            if (!structured) return "没问出新东西。试试带结构词：为什么、边界、代价、对比、举个例子。";
            return "问法有结构但没碰到隐藏考点——换一个更具体的切入角度。";
        }

        Round last() {
            return rounds.isEmpty() ? null : rounds.get(rounds.size() - 1);
        }

        /** 一轮追问的完整记录。 */
        static final class Round {
            String ask;
            String normalized;
            String reply;
            List<String> hitTags;
            boolean structured;
            boolean repeated;
            int quality;
            String tip;
        }
    }

    static final class IvSession {
        String id;
        String ownerId;
        String posId;
        String posName;
        final List<IvQuestion> questions = new ArrayList<>();
        int qIndex = 0;
        int turnCount = 0;

        IvQuestion cur() {
            return qIndex < questions.size() ? questions.get(qIndex) : null;
        }

        /** 推进到下一题；已是最后一题返回 null 并把当前指针推过界。 */
        IvQuestion next() {
            if (qIndex < questions.size()) qIndex++;
            return cur();
        }
    }

    private static final List<String> STRUCTURE_WORDS = List.of(
            "为什么", "边界", "代价", "对比", "区别", "举个例子", "举例", "量化", "多少", "数据",
            "如果", "假设", "失败", "异常", "线上", "压测", "权衡");

    private static final List<String> DEFLECT = List.of(
            "这块……我平时没太留意，应该就是常规配置吧？",
            "嗯，这个说来话长——总之照文档做就行，没出过问题。",
            "这个我没实际处理过，感觉影响不大。",
            "应该说……大家都是这么做的，我沿用了团队的方案。",
            "这块有专门的中间件处理吧，我不太清楚细节。");
}
