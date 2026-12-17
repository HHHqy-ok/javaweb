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
 *   <li><b>追问的方向</b>由本地规则决定（hint / deep / edge 三档，见 ScoringEngine.decide），
 *       保证策略稳定、可测、不随模型心情漂移；</li>
 *   <li><b>怎么开口</b>全交给模型：它可以说一句、说三句，可以只应一声就接着问，
 *       也可以先质疑再问。规则只是"心里的倾向"，不许念出来。</li>
 * </ul>
 * 模型挂掉、超时、返回不合格式，一律返回空，由调用方退回规则话术——面试不能因为外网抖动就中断。
 */
@Service
public class LlmInterviewer {

    private static final Logger log = LoggerFactory.getLogger(LlmInterviewer.class);

    /**
     * 面试官这一轮说的整段话。
     * <p>
     * 刻意不拆成「点评 + 提问」两个字段：一旦强制两段，模型就必然写成判卷腔
     * （"你说的X，但没讲到Y。" + "那Z呢？"）。让它整段自由说，才像人在讲话。
     * 追问那一句由 {@link #lastQuestion(String)} 事后从整段里摘出来，只用于落库做下一轮题干。
     */
    public record Talk(String say) {}

    /** 组装提示词需要的全部上下文，避免方法签名过长。 */
    public record Ctx(String posName, String level, String question, String answer,
                      List<String> hits, List<String> missing,
                      int round, String type, String lastFollowup,
                      List<String> history,
                      String posFocus, String topDim) {

        /** 兼容旧的 10 参数调用（未注入岗位画像时，模型退化为通用追问）。 */
        public Ctx(String posName, String level, String question, String answer,
                   List<String> hits, List<String> missing,
                   int round, String type, String lastFollowup,
                   List<String> history) {
            this(posName, level, question, answer, hits, missing,
                    round, type, lastFollowup, history, null, null);
        }
    }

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
            Optional<Talk> parsed = parse(raw);
            if (parsed.isEmpty()) {
                log.warn("面试官话术不可用，退回规则话术（{}ms）：{}", System.currentTimeMillis() - t0, brief(raw));
                return Optional.empty();
            }
            // 规则判定这题不追问，模型就一个字的问题也不许问——否则它会自己编下一道题
            if (c.type() == null) {
                String t = cutQuestion(parsed.get().say());
                if (t.isBlank()) return Optional.empty();
                return Optional.of(new Talk(t));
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
                你是这场技术面试的面试官，对面坐着一个候选人。你要跟他"聊"，不是给他打分。

                怎么说话：
                1. 像一个真人：短句、口语，可以带自己的判断和情绪。不要书面语，不要「首先/其次/综上」。
                2. 一次说 1~3 句，合计不超过 80 个字。宁短不长。
                3. 你的反应可以很随意，比如——
                   · 接住他某个说法再往下问（「你说调到 50，那 CPU 是从哪开始顶不住的」）
                   · 直接质疑（「这个数我不太信」）
                   · 说"等一下"，把话头拽回来（「等一下，你刚才说的那个是另一码事」）
                   · 顺着他举例（「我们线上也遇到过，不过我们是反过来的」）
                   · 只应一声就接着问（「行，那你说说……」）
                4. 整段话里最多一个问号，只问一个问题。也可以这轮不问。
                5. 不要复述题目原句，不要一次抛三连问，不要做总结陈词。

                硬禁止：
                · 禁止「你提到了X，但没讲到Y」这种逐条对照式的话——那是在批卷子，不是在面试。
                · 禁止「很好」「不错」「思路清晰」「讲得挺清楚」这类空夸。
                · 禁止说分数、考点、命中、维度这些系统内部词。
                · 禁止编造他的经历，禁止替他补他没说过的话。
                · 禁止重复你已经问过的内容。他上次答得含糊，可以换个角度再戳，
                  但别换汤不换药地把同一个问题再问一遍。
                · 这一题聊完时，只说这题完了，不要讲「今天先到这儿」「你还有什么想问我的」
                  这类整场收尾的话——后面还有别的题。
                · **你没有出题的权力。**题目由系统发，你只能在他这段回答的基础上追问。
                  想到一个跟本题无关的新问题，也不能问——那会让你看起来在自说自话。
                · 别每轮都用同一个开场（连着说「行，这题先到这儿」会显得像复读机），换个说法。

                只输出一个 JSON 对象，不要代码块，不要解释：
                {"say":"你要说的那一整段话"}
                """;
    }

    private static String userPrompt(Ctx c) {
        return """
                岗位：%s
                本场强度：%s
                这是这道题的第 %d 轮。

                【题目】%s
                【他刚才说】%s
                %s
                %s
                【他这段话里大致讲到的】%s
                【明显绕开没说的】%s

                【你心里想往哪走（别把这句念出来，它只是倾向）】%s
                %s
                把上面这些消化掉，用你自己的话说出来。
                """.formatted(
                nz(c.posName()),
                levelText(c.level()),
                c.round() + 1,
                clip(nz(c.question()), 300),
                clip(nz(c.answer()), 900),
                history(c.history()),
                thinNotice(c.answer()),
                join(c.hits()),
                join(c.missing()),
                typeText(c.type()),
                posCaliberNotice(c)
        );
    }

    /**
     * 岗位化追问：把这个岗位"该往哪压"的口径告诉模型。
     * 关键是把 caliber 当作追问方向，而不是评分术语——不允许模型把这段念出来。
     */
    private static String posCaliberNotice(Ctx c) {
        StringBuilder sb = new StringBuilder();
        if (c.posFocus() != null && !c.posFocus().isBlank()) {
            sb.append("\n【这个岗位的追问风格】").append(clip(c.posFocus(), 200))
              .append("\n追问时贴合这个风格，但不要复述这些话，也不要说出「风格」「口径」这类词。\n");
        }
        if (c.topDim() != null && !c.topDim().isBlank()) {
            sb.append("【本场最看重的能力】").append(c.topDim())
              .append("。往下压的时候优先压这个方向，但别直接说这个维度名。\n");
        }
        return sb.toString();
    }

    /**
     * 他说"不知道"的时候，最忌讳面试官顺着台阶就下——一句"行，这题先到这儿"就换题，
     * 连续几题都这样，整场就变成同义反复。这里明确要求给台阶、换个更具体的角度再拉一次。
     */
    private static String thinNotice(String answer) {
        if (answer == null) return "";
        String bare = answer.replaceAll("\\s+", "");
        if (bare.length() >= 12) return "";
        return "\n⚠ 他这句几乎没内容（就说了「" + clip(bare, 20) + "」这种）。"
                + "别顺着台阶下、别直接收题：先给个台阶（「没做过也正常」「这个不常用」），"
                + "再换一个更具体、更好开口的角度问他一次。\n";
    }

    /** 前面几轮聊过什么：不给这段，模型每轮都在对同一条回答做孤立点评，必然复读。 */
    private static String history(List<String> h) {
        if (h == null || h.isEmpty()) return "【前面没聊过，这是这题的第一句】";
        StringBuilder sb = new StringBuilder("【前面聊过的】\n");
        for (String s : h) sb.append(s).append('\n');
        return sb.toString().stripTrailing();
    }

    private static String levelText(String level) {
        return switch (level == null ? "" : level) {
            case "basic" -> "基础面（语气平和，允许他想一会儿）";
            case "pressure" -> "压力面（语气直接，敢当场说你不信，但不人身攻击）";
            default -> "标准面（正常聊天节奏）";
        };
    }

    /** 三档追问的语义，写成"倾向"而不是"任务"，避免模型把它当指令念出来。 */
    private static String typeText(String type) {
        if (type == null) {
            return "这题到此为止，这一轮不要再提问。你只需要说一句收尾的话，比如「行，这题先到这儿」。"
                    + "如果他刚才是没答上来，可以带一句缓和（「这个确实偏门」），不用让他难堪。"
                    + "严禁自己编下一道题、严禁预告下一题的内容——下一题由系统出，你一开口就会穿帮。"
                    + "也不要讲「今天先到这儿」「你还有什么想问我的」这类整场结束的话。";
        }
        return switch (type) {
            case "hint" -> "他还没说到点子上，你想用提问把他往那个方向拽一把，但别把答案直接告诉他。";
            case "deep" -> "他答得还行，你想再往下压一层：问原理、问数据、问为什么这么选。";
            case "edge" -> "你想试试这套做法撑不住的地方：什么情况下会失效、代价是什么、炸了怎么兜。";
            default -> "你顺着他的话再往下一层。";
        };
    }

    /* ============================================================
       解析与清洗
       ============================================================ */

    private Optional<Talk> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String json = extractJson(raw);
        if (json == null) return Optional.empty();

        try {
            JsonNode n = mapper.readTree(json);
            String say = n.path("say").asText("");
            // 兼容模型偶尔还按老格式吐 reaction/followup
            if (say.isBlank()) {
                String r = n.path("reaction").asText("");
                String f = n.path("followup").asText("");
                say = (r + (f.isBlank() ? "" : f)).trim();
            }
            say = tidy(say);
            if (say.isBlank()) return Optional.empty();

            // 整段最多留一个问号，多出来的砍掉（模型偶尔还是会连抛三问）
            say = oneQuestionOnly(say);
            return Optional.of(new Talk(say));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** 去引号、压空白、去掉模型爱加的语气前缀，超长截到完整分句。 */
    static String tidy(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        t = t.replaceAll("^[\"'「『]+|[\"'」』]+$", "").trim();
        return clipSentence(t, 120);
    }

    /**
     * 只保留第一个问句，后面的问句改成陈述收尾（直接砍会断句）。
     * 大多数情况下模型只问一个，这里兜住偶尔的"连环炮"。
     */
    static String oneQuestionOnly(String s) {
        if (s == null || s.isBlank()) return "";
        int first = indexOfQuestion(s);
        if (first < 0) return s.trim();
        String head = s.substring(0, first + 1);
        String tail = s.substring(first + 1);
        // 尾巴里还有问号，就把尾巴整段丢掉
        if (indexOfQuestion(tail) >= 0) {
            return head.trim();
        }
        return s.trim();
    }

    /**
     * 从整段话里摘出最后那个问句，作为下一轮的题干（落库用）。
     * 摘不到就返回空，由调用方用模板补一个。
     */
    public static String lastQuestion(String s) {
        if (s == null || s.isBlank()) return "";
        int q = s.lastIndexOf('？');
        if (q < 0) q = s.lastIndexOf('?');
        if (q < 0) return "";
        // 句子边界只认句末标点：逗号是句子内部停顿，按逗号切会把「那缓存没命中时」丢掉。
        // 前一个问号也算边界——「A？B？」里的 B 才是这一轮真正问的那句。
        int from = Math.max(
                Math.max(s.lastIndexOf('。', q - 1), s.lastIndexOf('！', q - 1)),
                Math.max(s.lastIndexOf('？', q - 1), s.lastIndexOf('?', q - 1)));
        String frag = s.substring(from + 1, q + 1).trim()
                .replaceAll("^[，,。；;\\s]+", "");
        if (frag.length() < 4) return "";
        // 太长的问句（把陈述也带进来了）就只取最后一个逗号之后
        if (frag.length() > 60) {
            int c = frag.lastIndexOf('，');
            if (c > 0) frag = frag.substring(c + 1).trim();
        }
        return frag;
    }

    /**
     * 砍掉那个问句：从问号往前回溯到最近的句末标点，整句丢掉。
     * <p>
     * 注意不能只截到问号处，那样会留下半句「那你说说接口参数校验怎么做」再补个句号，
     * 等于把编出来的题改个标点又念了一遍。
     */
    static String cutQuestion(String s) {
        if (s == null) return "";
        int q = indexOfQuestion(s);
        if (q < 0) return s.trim();

        String before = s.substring(0, q);
        int from = Math.max(before.lastIndexOf('。'), before.lastIndexOf('！'));
        // 整段话就只有这一个问句，没有可留的陈述 → 作废
        if (from < 0) return "";
        return before.substring(0, from + 1).trim();
    }

    private static int indexOfQuestion(String s) {
        int a = s.indexOf('？');
        int b = s.indexOf('?');
        if (a < 0) return b;
        if (b < 0) return a;
        return Math.min(a, b);
    }

    /** 剥掉 ```json 围栏和前后废话，只留第一个完整的 JSON 对象。 */
    private static String extractJson(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return raw.substring(start, end + 1);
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
