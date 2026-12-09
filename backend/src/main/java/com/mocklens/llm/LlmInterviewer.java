package com.mocklens.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * 让模型来当面试官开口说话。
 * <p>
 * 分工是刻意划清的：
 * <ul>
 *   <li><b>说什么方向</b>由本地规则决定（hint / deep / edge 三档，见 ScoringEngine.decide），
 *       保证追问策略稳定、可测、不会随模型心情漂移；</li>
 *   <li><b>怎么说</b>交给模型，于是同一档追问每次措辞不同，能接住候选人原话里的细节。</li>
 * </ul>
 * 模型挂掉、超时、返回不合格式，一律返回空，由调用方退回规则话术——面试不能因为外网抖动就中断。
 */
@Service
public class LlmInterviewer {

    private static final Logger log = LoggerFactory.getLogger(LlmInterviewer.class);

    /** 面试官这一轮要说的话。followup 为空表示不再追问。 */
    public record Talk(String reaction, String followup) {}

    /** 组装提示词需要的全部上下文，避免方法签名过长。 */
    public record Ctx(String posName, String level, String question, String answer,
                      List<String> hits, List<String> missing,
                      int round, String type, String lastFollowup) {}

    private final LlmClient client;
    private final ObjectMapper mapper;

    public LlmInterviewer(LlmClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    public boolean available() {
        return client.available();
    }

    /* ============================================================
       对外
       ============================================================ */

    public Optional<Talk> talk(Ctx c) {
        if (!client.available()) return Optional.empty();
        long t0 = System.currentTimeMillis();
        try {
            String raw = client.chat(systemPrompt(), userPrompt(c));
            Optional<Talk> parsed = parse(raw, c.type(), c.lastFollowup());
            if (parsed.isEmpty()) {
                log.warn("面试官话术不可用，退回规则话术（{}ms）：{}", System.currentTimeMillis() - t0, brief(raw));
                return Optional.empty();
            }
            return parsed;
        } catch (Exception e) {
            log.warn("调用模型失败，退回规则话术（{}ms）：{}", System.currentTimeMillis() - t0, e.toString());
            return Optional.empty();
        }
    }

    /* ============================================================
       提示词
       ============================================================ */

    private static String systemPrompt() {
        return """
                你是一位带过多年团队的技术面试官，正在面试一位候选人。
                你说的话会被直接念给对方听；评分由系统另外算，所以你不用在话里提分数、提「考点」「命中」。

                说话要求：
                1. 只用中文口语，像正常人讲话，不用书面语，不要「首先/其次/综上」这类词。
                2. 每次只说一到两句，合计不超过 55 个字。宁短不长。
                3. 第一句必须是对他刚才那段话的具体回应：可以引入他原话里的 6~12 个字，也可以点出他没讲到的那一处。
                   禁止泛泛地夸「很好」「不错」「思路清晰」。
                4. 如果要追问，追问他刚说的内容往下走；不要复述题目原句，不要一次问两个问题。
                5. 不要替他说他没说过的话，不要编造他的经历。
                6. 不用感叹号堆情绪，不用「哈哈」「呢」这类语气词收尾。

                只输出一个 JSON 对象，不要代码块，不要任何解释：
                {"reaction":"回应他刚才说的话","followup":"追问；这一题不再追问就填空字符串"}
                """;
    }

    private static String userPrompt(Ctx c) {
        return """
                岗位：%s
                本场强度：%s
                关于这道题，这是我第 %d 次问他。

                【题目】%s
                【他刚才的回答】%s
                【回答里已经讲到的点】%s
                【完全没碰到的点】%s
                【我上一句问过他】%s

                【这次追问我该往哪儿走】%s
                """.formatted(
                nz(c.posName()),
                levelText(c.level()),
                c.round() + 1,
                clip(nz(c.question()), 300),
                clip(nz(c.answer()), 800),
                join(c.hits()),
                join(c.missing()),
                nz(c.lastFollowup()).isBlank() ? "（还没追问过）" : nz(c.lastFollowup()),
                typeText(c.type())
        );
    }

    private static String levelText(String level) {
        return switch (level == null ? "" : level) {
            case "basic" -> "基础面（语气平和，允许对方想一会儿）";
            case "pressure" -> "压力面（语气直接，会当场指出漏洞，但不人身攻击）";
            default -> "标准面（正常交流节奏）";
        };
    }

    /** 三档追问的语义，直接写进提示词，避免模型把「边界」问成「细节」。 */
    private static String typeText(String type) {
        if (type == null) return "这题到此为止，followup 必须返回空字符串。";
        return switch (type) {
            case "hint" -> "他没答到关键处，用提问的方式把他往那一点上引，别直接把答案给他。";
            case "deep" -> "他答得还可以，往下压一层：问原理、问数据、问为什么这样选而不是那样。";
            case "edge" -> "问边界：什么情况下这套做法不成立、代价是什么、出问题怎么兜底。";
            default -> "顺着他的回答再往下问一层。";
        };
    }

    /* ============================================================
       解析与清洗
       ============================================================ */

    private Optional<Talk> parse(String raw, String type, String lastFollowup) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String json = extractJson(raw);
        if (json == null) return Optional.empty();

        try {
            JsonNode n = mapper.readTree(json);
            String reaction = clipSentence(n.path("reaction").asText(""), 60);
            String followup = clipSentence(n.path("followup").asText(""), 60);

            if (reaction.isBlank()) return Optional.empty();
            // 模型有时会把题目原句再抄一遍当追问，或者复读上一句
            if (lastFollowup != null && !lastFollowup.isBlank() && same(followup, lastFollowup)) followup = "";
            if (type == null) followup = "";
            return Optional.of(new Talk(reaction, followup));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** 剥掉 ```json 围栏和前后废话，只留第一个完整的 JSON 对象。 */
    private static String extractJson(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return raw.substring(start, end + 1);
    }

    private static boolean same(String a, String b) {
        return norm(a).equals(norm(b));
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("[\\s，。！？、,.!?\"'「」]", "");
    }

    /** 口语短句按标点断，超长就截到最后一个完整分句，避免半句话。 */
    static String clipSentence(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        t = t.replaceAll("^[\"'「『]+|[\"'」』]+$", "").trim();
        if (t.length() <= max) return t;
        String head = t.substring(0, max);
        int cut = Math.max(head.lastIndexOf('。'), Math.max(head.lastIndexOf('？'), head.lastIndexOf('！')));
        if (cut > max / 2) return head.substring(0, cut + 1);
        return head + "…";
    }

    private static String join(List<String> xs) {
        if (xs == null || xs.isEmpty()) return "（无）";
        return String.join("、", xs.subList(0, Math.min(6, xs.size())));
    }

    private static String clip(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String brief(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) + "…" : t;
    }
}
