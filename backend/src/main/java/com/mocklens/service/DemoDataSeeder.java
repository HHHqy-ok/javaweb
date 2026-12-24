package com.mocklens.service;

import com.mocklens.domain.CheckinEntity;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.dto.AnswerRequest;
import com.mocklens.dto.StartRequest;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.llm.LlmSettings;
import com.mocklens.repo.CheckinRepository;
import com.mocklens.repo.SessionRepository;
import com.mocklens.repo.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 演示数据种子：给预置账号生成一段「像真的被用过」的历史——
 * 已评分的多场面试、错题本、训练目标、每日打卡、笔记与反馈。
 *
 * <p>评审/演示打开统计页、成长曲线、管理端时不再是一片空白，能直接看到
 * 六维分布、进步趋势与跨学员汇总的真实口径效果。</p>
 *
 * <p>边界（三条，缺一不播）：</p>
 * <ul>
 *   <li>配置开关 {@code mocklens.demo-seed}（默认开，MOCKLENS_DEMO_SEED=false 可关）；</li>
 *   <li>内存库（自动化测试）一律跳过，不污染测试基线；</li>
 *   <li>演示账号已有已完结场次就跳过——用户的 data/ 库里既有数据永远不被改动。</li>
 * </ul>
 *
 * <p>数据全部走正式服务层（开考→作答→结算→错题同步），评分口径与真实使用
 * 完全一致；播种期间临时关闭模型话术，避免首次启动被外网拖慢，播完恢复。</p>
 */
@Service
public class DemoDataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final ZoneId ZONE = ZoneId.systemDefault();

    private final AuthService auth;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final CheckinRepository checkins;
    private final InterviewService interviews;
    private final MistakeService mistakes;
    private final GoalService goals;
    private final NoteService notes;
    private final FeedbackService feedback;
    private final KnowledgeBaseService kb;
    private final LlmSettings llmSettings;
    private final Random random = new Random();

    @Value("${mocklens.demo-seed:true}")
    private boolean enabled;

    @Value("${spring.datasource.url:}")
    private String dbUrl;

    public DemoDataSeeder(AuthService auth, UserRepository users, SessionRepository sessions,
                          CheckinRepository checkins, InterviewService interviews,
                          MistakeService mistakes, GoalService goals, NoteService notes,
                          FeedbackService feedback, KnowledgeBaseService kb,
                          LlmSettings llmSettings) {
        this.auth = auth;
        this.users = users;
        this.sessions = sessions;
        this.checkins = checkins;
        this.interviews = interviews;
        this.mistakes = mistakes;
        this.goals = goals;
        this.notes = notes;
        this.feedback = feedback;
        this.kb = kb;
        this.llmSettings = llmSettings;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        if (!enabled) return;
        // 内存库 = 自动化测试环境，绝不播种
        if (dbUrl != null && dbUrl.contains(":mem:")) return;

        UserEntity demo = users.findByUsername("demo").orElse(null);
        if (demo == null) {
            auth.seed(); // 预置账号兜底（正常情况下 AuthService 自己会先跑）
            demo = users.findByUsername("demo").orElse(null);
        }
        if (demo == null) return;
        // 已有数据 = 真实使用过的库，一条都不动
        if (!sessions.findByOwnerIdAndStatusOrderByStartedAtDesc(demo.getId(), "FINISHED").isEmpty()) return;

        boolean llmWasEnabled = llmSettings.isEnabled();
        llmSettings.setEnabled(false);
        try {
            doSeed(demo);
            log.info("演示数据播种完成：demo + 3 位示例学员，共 {} 场已评分面试", seededSessions);
        } catch (Exception e) {
            log.warn("演示数据播种未完成（不影响系统使用）：{}", e.getMessage());
        } finally {
            llmSettings.setEnabled(llmWasEnabled);
        }
    }

    private int seededSessions = 0;

    /** 一位示例学员的画像：账号、昵称、业务线、场次质量剧本。 */
    private record Actor(String username, String nickname, String bizLine, int[] qualityPlan) {}

    private void doSeed(UserEntity demo) {
        List<Actor> actors = List.of(
                new Actor("stu_chen", "陈晨", "campus", new int[]{0, 2, 1, 0, 2}),
                new Actor("stu_lin", "林小满", "enterprise", new int[]{1, 2, 0, 1}),
                new Actor("stu_zhou", "周奕", "personal", new int[]{2, 1, 2})
        );
        List<UserEntity> people = new ArrayList<>();
        people.add(demo);
        for (Actor a : actors) {
            UserEntity u = users.findByUsername(a.username()).orElse(null);
            if (u == null) {
                try {
                    Map<String, Object> reg = auth.register(a.username(), a.nickname(), "123456",
                            "student", a.bizLine(), null);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> uv = (Map<String, Object>) reg.get("user");
                    u = users.findById(String.valueOf(uv.get("id"))).orElse(null);
                } catch (Exception e) {
                    log.info("示例学员 {} 已存在或注册失败，跳过：{}", a.username(), e.getMessage());
                }
            }
            if (u != null) people.add(u);
        }

        // 每人按剧本排几场：demo 4 场，示例学员按质量计划来
        for (UserEntity u : people) {
            int n = u.getUsername().equals("demo") ? 4
                    : people.indexOf(u) == 1 ? 4 : people.indexOf(u) == 2 ? 3 : 2;
            List<Kb.Position> allowed = new ArrayList<>();
            for (Kb.Position p : kb.positions()) {
                if (kb.allows(u.getBizLine() == null ? "personal" : u.getBizLine(), p.id())) allowed.add(p);
            }
            if (allowed.isEmpty()) continue;
            for (int j = 0; j < n; j++) {
                int daysAgo = 11 - j * 3 - random.nextInt(2); // 从 11 天前铺到最近两天
                int quality = (j * 2 + random.nextInt(2)) % 3; // 0=good 1=mid 2=weak 循环错开
                runSession(u, allowed.get(j % allowed.size()), daysAgo, quality);
            }
            mistakes.sync(u.getId());
        }

        seedExtras(demo);
    }

    /** 走真实链路跑完一场：开考 → 逐题作答（含追问）→ 结算，再把时间平移到过去几天。 */
    private void runSession(UserEntity u, Kb.Position pos, int daysAgo, int quality) {
        try {
            StartRequest req = new StartRequest(pos.id(), "standard", 5, "text", null,
                    u.getBizLine(), "manual");
            Map<String, Object> started = interviews.start(req, u.getId());
            String sessionId = String.valueOf(started.get("sessionId"));

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> questions = (List<Map<String, Object>>) started.get("questions");
            for (Map<String, Object> brief : questions) {
                String qid = String.valueOf(brief.get("id"));
                Kb.Question q = kb.question(qid).orElse(null);
                if (q == null) continue;
                Map<String, Object> out = interviews.answer(sessionId,
                        new AnswerRequest(qid, answerFor(q, quality, 0), 45_000 + random.nextInt(60_000), null, null),
                        u.getId());
                // 追问轮：第一轮追问正常接住，第二轮开始质量递减——
                // 真实作答不可能每轮追问都满分，这样 comm 维度才不会全员 90+
                int guard = 0;
                while (out.get("followUp") != null && guard++ < 6) {
                    int fq = Math.min(quality + (guard - 1), 2); // 追问越深越吃力
                    out = interviews.answer(sessionId,
                            new AnswerRequest(qid, answerFor(q, fq, guard),
                                    20_000 + random.nextInt(30_000), null, null),
                            u.getId());
                }
            }
            interviews.finish(sessionId, u.getId());

            // 时间平移：把这场铺到过去的日子里，成长曲线与活跃度才像持续使用
            SessionEntity s = sessions.findById(sessionId).orElse(null);
            if (s != null) {
                long base = LocalDate.now(ZONE).minusDays(daysAgo)
                        .atTime(9 + random.nextInt(9), random.nextInt(60))
                        .atZone(ZONE).toInstant().toEpochMilli();
                s.setStartedAt(base);
                s.setEndedAt(base + (20 + random.nextInt(25)) * 60_000L);
                sessions.save(s);
            }
            seededSessions++;
        } catch (Exception e) {
            log.info("播种一场面试未完成（{} / {}）：{}", u.getUsername(), pos.id(), e.getMessage());
        }
    }

    /** 按质量档生成作答文本：关键词都来自题目的评分要点，分数差异完全由命中数决定。 */
    private String answerFor(Kb.Question q, int quality, int round) {
        List<String> kws = new ArrayList<>();
        if (q.points() != null) for (Kb.Point p : q.points()) if (p.kw() != null) kws.addAll(p.kw());
        if (kws.isEmpty()) kws.add("实践");
        StringBuilder sb = new StringBuilder();
        if (quality == 2) {
            sb.append("这块我了解得不太深，只能说个大概：应该和").append(kws.get(0))
              .append("有关系，具体怎么落地我说不准，实际工作中我会先查资料再动手。");
            return sb.toString();
        }
        int take = quality == 0 ? kws.size() : Math.max(2, kws.size() / 2);
        sb.append("我的思路是分三步：");
        for (int i = 0; i < Math.min(take, kws.size()); i++) {
            sb.append(i == 0 ? "先" : i % 2 == 1 ? "再" : "然后");
            sb.append("抓住「").append(kws.get(i)).append("」这个关键点");
            sb.append(i == Math.min(take, kws.size()) - 1 ? "。" : "；");
        }
        if (round > 0) sb.append("补充一点：上面提到的每一步我都会留好数据，方便复盘和量化效果。");
        else sb.append("最后收个口：这套做法在之前的项目里验证过，能直接对上岗位的日常产出。");
        return sb.toString();
    }

    /** 目标、打卡、笔记、反馈：让「学习闭环」各页一打开就有内容。 */
    private void seedExtras(UserEntity demo) {
        try { goals.save(demo.getId(), "be", 82, 6, 14); } catch (Exception ignored) { }
        try { goals.save("stu_chen", "fe", 75, 4, 10); } catch (Exception ignored) { }

        LocalDate today = LocalDate.now(ZONE);
        for (int i = 0; i < 12; i++) {
            if (random.nextDouble() < 0.3) continue; // 留几个空档，连续天数才真实
            CheckinEntity c = new CheckinEntity();
            c.setOwnerId(demo.getId());
            c.setDay(today.minusDays(i).toString());
            c.setCreatedAt(today.minusDays(i).atTime(8 + random.nextInt(12), random.nextInt(60))
                    .atZone(ZONE).toInstant().toEpochMilli());
            checkins.save(c);
        }

        try {
            notes.add(demo.getId(), "复盘：追问轮被压到表达清晰度，下次作答先给结论再展开，别绕。", null, null);
            notes.add(demo.getId(), "错题本里「事务隔离级别」反复出现，安排两天刷知识条目 + 一场弱项专练。", null, null);
        } catch (Exception ignored) { }

        try { feedback.submit("stu_chen", "弱项专练换题很准，希望能看到每道题的历史作答对比。", "陈晨"); } catch (Exception ignored) { }
        try { feedback.submit("stu_lin", "面试官模式里候选人的回答有点好挖，希望能加个更狡猾的难度档。", null); } catch (Exception ignored) { }
    }
}
