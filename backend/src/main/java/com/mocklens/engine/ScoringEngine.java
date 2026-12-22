package com.mocklens.engine;

import com.mocklens.kb.Kb;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规则化评分引擎。
 *
 * 设计原则：所有分数都必须能落到「某个要点的关键词」或「某种语言特征」上，
 * 因此引擎不调用大模型，纯本地可复现；大模型只用于追问措辞的可选增强。
 * 前端在离线模式下复用同一套口径，保证线上/离线报告一致。
 */
@Service
public class ScoringEngine {

    private static final Pattern CN = Pattern.compile("[\\u4e00-\\u9fa5]");
    private static final Pattern[] STRUCT = {
            Pattern.compile("(^|[，,。；;])(第[一二三四五]|首先|其次|然后|接着|最后|一是|二是|三是|另外|还有)"),
            Pattern.compile("[①②③④⑤]"),
            Pattern.compile("(^|[，,。；;\\s])([1-5])[、.．)）]")
    };
    private static final Pattern CAUSE = Pattern.compile("(因为|所以|因此|导致|原因在|由于|从而|也就是说|这意味着)");
    private static final Pattern CONTRAST = Pattern.compile("(但是|不过|相比|区别在于|而(?!且)|取舍|代价|反过来|另一方面|缺点是)");
    private static final Pattern CONCLUSION = Pattern.compile("(我的理解|核心是|简单说|结论是|一句话|本质上是|本质上|我认为)");
    private static final Pattern MECH = Pattern.compile("(原理|底层|源码|机制|内部|实现上|结构是|流程是|本质|数据结构|算法)");
    private static final Pattern BOUND = Pattern.compile("(边界|极端|如果|万一|缺点是|代价|权衡|取舍|不适用|限制|风险|回退|兜底)");
    private static final Pattern FILLER = Pattern.compile("(嗯|呃|啊|那个|就是说|然后就是|反正|怎么说呢|这个这个)");
    private static final Pattern NUM = Pattern.compile("\\d+(\\.\\d+)?\\s*(%|ms|秒|倍|万|台|个|次|层|行|QPS|TPS)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SENT = Pattern.compile("[。！？；\\n]");
    private static final Pattern QUOTE_SPLIT = Pattern.compile("(?<=[。！？；])|\\n");
    private static final Pattern JD_SPLIT = Pattern.compile("[\\s/·]+");

    /* ---------------- 文本归一 ---------------- */
    static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "").toLowerCase();
    }

    static boolean hasKw(String text, String kw) {
        if (kw == null) return false;
        String k = kw.replaceAll("\\s+", "").toLowerCase();
        if (k.isEmpty()) return false;
        if (k.matches("[0-9]+")) {
            return Pattern.compile("(^|[^0-9])" + k + "($|[^0-9])").matcher(text).find();
        }
        if (k.length() == 1 && CN.matcher(k).find()) return false; // 单字太容易误命中
        return text.contains(k);
    }

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int c = 0;
        while (m.find()) c++;
        return c;
    }

    /* ---------------- 主流程 ---------------- */
    public Analysis analyze(String text, Kb.Question q, Kb.Position pos, Integer rate) {
        String raw = text == null ? "" : text.trim();
        String n = norm(raw);
        int len = n.length();

        List<Hit> hits = new ArrayList<>();
        List<Missing> misses = new ArrayList<>();
        List<Kb.Point> points = q.points() == null ? List.of() : q.points();
        double totW = 0, hitW = 0;
        for (Kb.Point p : points) {
            List<String> matched = new ArrayList<>();
            if (p.kw() != null) {
                for (String k : p.kw()) if (hasKw(n, k)) matched.add(k);
            }
            totW += p.w();
            if (!matched.isEmpty()) {
                hits.add(new Hit(p.tag(), p.w(), matched));
                hitW += p.w();
            } else {
                misses.add(new Missing(p.tag(), p.w()));
            }
        }
        if (totW <= 0) totW = 1;

        List<String> bonusTags = new ArrayList<>();
        double bonusW = 0;
        if (q.bonus() != null) {
            for (Kb.Bonus b : q.bonus()) {
                boolean hit = b.kw() != null && b.kw().stream().anyMatch(k -> hasKw(n, k));
                if (hit) {
                    bonusTags.add(b.tag());
                    bonusW += b.w();
                }
            }
        }

        double cov = hitW / totW;
        if (len < 25) cov *= 0.55;
        else if (len < 45) cov *= 0.8;
        cov = Math.min(1.0, cov + bonusW * 0.02);

        /* 逻辑：结构词 / 因果 / 对比 / 结论先行 */
        int st = 0;
        for (Pattern p : STRUCT) st += count(p, raw);
        int cause = count(CAUSE, raw);
        int con = count(CONTRAST, raw);
        int lead = CONCLUSION.matcher(raw.length() > 40 ? raw.substring(0, 40) : raw).find() ? 1 : 0;
        double logic = 34 + Math.min(st, 4) * 9 + Math.min(cause, 3) * 6
                + Math.min(con, 3) * 7 + lead * 13 + cov * 9;
        if (len < 40) logic -= 18;
        logic = clamp(logic, 12, 100);

        /* 深度：机制 + 边界 + 数字 + 取舍 */
        int mech = count(MECH, raw);
        int bound = count(BOUND, raw);
        int nums = count(NUM, raw);
        double depth = 30 + Math.min(mech, 3) * 10 + Math.min(bound, 3) * 9
                + Math.min(nums, 3) * 6 + Math.min(con, 2) * 6;
        depth += cov * 20;
        if (len > 220) depth += 5;
        if (len < 50) depth -= 16;
        depth = clamp(depth, 10, 100);

        /* 表达：句长 / 填充词 / 语速（有录音时） */
        int sents = 0;
        for (String s : SENT.split(raw)) if (s.trim().length() > 1) sents++;
        int avgSent = sents > 0 ? (int) Math.round((double) len / sents) : len;
        int fill = count(FILLER, raw);
        double expr = 68;
        if (len < 30) expr -= 26;
        else if (len < 70) expr -= 10;
        if (avgSent > 60) expr -= 12;
        if (avgSent < 8 && sents > 3) expr -= 8;
        expr -= Math.min(fill * 6, 24);
        if (st >= 2) expr += 8;
        if (rate != null && rate > 0) {
            if (rate >= 170 && rate <= 270) expr += 12;
            else if (rate > 330 || rate < 110) expr -= 16;
            else if (rate > 290) expr -= 6;
        }
        expr = clamp(expr, 12, 100);

        /* 岗位匹配：JD 术语覆盖 */
        int jdHit = 0;
        for (String j : pos.jd() == null ? List.<String>of() : pos.jd()) {
            boolean any = false;
            for (String part : JD_SPLIT.split(j)) {
                if (!part.isBlank() && hasKw(n, part)) { any = true; break; }
            }
            if (any) jdHit++;
        }
        int jdTot = Math.max(1, pos.jd() == null ? 0 : pos.jd().size());
        double match = 42 + ((double) jdHit / jdTot) * 58;
        match = Math.min(100, match * (0.6 + cov * 0.5));

        String quote = pickQuote(raw, hits.isEmpty() ? List.of() : hits.get(0).kws());

        return new Analysis(
                len, round2(cov), jdHit, mech, bound, con, nums, avgSent,
                hits, misses, bonusTags,
                (int) Math.round(logic), (int) Math.round(depth), (int) Math.round(expr),
                (int) Math.round(match), (int) Math.round(Math.min(100, cov * 100)),
                fill, st, quote, rate
        );
    }

    /* ---------------- 追问决策 ---------------- */
    /**
     * 第一轮按覆盖度选追问档位；第二轮必须换一档。
     * 之前两轮都可能落到 hint，导致同一句追问连问两遍——那是"没听懂在复读"。
     */
    public String decide(Analysis a, int round, String lastType) {
        if (round >= 2) return null;

        // 高分提前换题：首答就答到位（覆盖率高、几乎无漏点）不再硬凑追问；
        // 追问一轮后答得足够好，也少问一轮，减少作答疲劳。
        // 压力强度下由 InterviewService 对中低覆盖回答继续强制深挖，优秀回答同样放行。
        if (round == 0 && a.cov() >= 0.7 && a.missTags().size() <= 1) return null;
        if (round == 1 && a.cov() >= 0.6) return null;

        // 几乎没答上来（「不知道」「没做过」，十来个字）：第一轮必须给一次台阶，不能直接换题。
        // 原实现这里直接 return null，于是每道题面试官都只会说一句「行，这题就到这儿」——
        // 用户连续几题都只答几个字时，看到的就是"每题都说同一句话"。
        if (a.cov() < 0.12 && a.len() < 30) {
            return round == 0 ? "hint" : null;
        }

        if (round == 1) {
            if ("deep".equals(lastType)) return "edge";
            if ("edge".equals(lastType)) return a.cov() < 0.32 ? "hint" : "deep";
            return "deep";
        }
        if (a.cov() < 0.32) return "hint";
        if (a.cov() >= 0.58 && a.len() >= 60) return "deep";
        return "edge";
    }

    /** hint 档常用「你说要扩池——」这种预设用户立场的开场，用户未必这么说过。 */
    private static final Pattern SAY_LEAD = Pattern.compile("^你说([^—]{1,40})——\\s*");

    /**
     * 面试官真正说出口的那句话 = 对上一段回答的具体回应 + 本题追问。
     * 回应只允许引用两种可信依据：用户自己的原话、评分要点里明确没碰到的点。
     * 不再用「你提到「X」，」——X 是关键词表第一个命中项，经常是"问题""一个"这种废话。
     */
    public String followUpText(Kb.Question q, String type, Analysis a, String answer) {
        return followUpText(q, type, a, answer, null);
    }

    /**
     * 岗位化规则话术：模型不可用时，追问也要体现岗位风格。
     * 从 caliber.comm 里取出这一岗位"追问常往哪压"的一句，作为前缀；
     * 该句本身就是给人看的追问风格描述，读出来自然，不暴露内部维度词。
     */
    public String followUpText(Kb.Question q, String type, Analysis a, String answer, Kb.Position pos) {
        String body = q.fq() == null ? "" : q.fq().of(type);
        if (body == null || body.isBlank()) body = "能再具体一点吗？";
        body = trimClaim(body, answer);

        // 只有答得比较实（进入 deep/edge 压测）时才加岗位前缀，避免空泛回答被套话淹没
        String style = posStyle(pos, type, a);
        if (!style.isBlank()) body = style + body;

        String miss = worstMiss(a);
        boolean solid = a != null && a.cov() >= 0.55 && a.len() >= 80;

        if (solid && miss.isBlank()) return "这些你都讲到了，" + (style.isBlank() ? "我再往下压一层：" : "") + body;
        if (solid) {
            String quote = clip(a.quote(), 24);
            String lead = quote.isBlank() ? "有一点想跟你确认：" : "「" + quote + "」我记下了。不过";
            return lead + miss + "这块还没碰到。" + body;
        }
        if (miss.isBlank()) return body;
        if (a.len() < 40) return "先别急，没听到「" + miss + "」。" + body;
        return "没听到「" + miss + "」。" + body;
    }

    /** 从岗位 caliber.comm 生成追问前缀。只取画像里"追问"那一句的精简版，保持短、口语。 */
    private String posStyle(Kb.Position pos, String type, Analysis a) {
        if (pos == null || pos.caliber() == null) return "";
        boolean deep = "deep".equals(type) || "edge".equals(type);
        if (!deep || a == null || a.cov() < 0.4) return "";
        String comm = pos.caliber().get("comm");
        if (comm == null || comm.isBlank()) return "";
        // caliber.comm 形如「追问常向下压一层（数据量 ×100、被攻击、线上出事），看你有没有第二层答案。」
        // 取括号内最具象的一段作为追问方向，长度受限，避免整段念出来。
        int a1 = comm.indexOf('（'), b1 = comm.indexOf('）');
        String hint = (a1 >= 0 && b1 > a1) ? comm.substring(a1 + 1, b1) : comm;
        hint = hint.replace("看你有没有第二层答案", "").replace("，看你", "")
                   .replace("追问常向下压一层", "").trim();
        if (hint.length() < 4 || hint.length() > 40) return "";
        return "顺着这个岗的追问习惯，往「" + hint + "」上再压一层：";
    }

    /**
     * 「你说要扩池——」这个前提只在用户真说过的情况下保留；
     * 否则整段剥掉，宁可少一句铺垫，也不能替人说话。
     */
    private String trimClaim(String body, String answer) {
        Matcher m = SAY_LEAD.matcher(body);
        if (!m.find()) return body;
        if (overlap(m.group(1), answer)) return body;
        return body.substring(m.end());
    }

    /** claim 里六成以上的实词出现在用户答案中，就认为这个前提是他真说过的。 */
    private static final String STOP_CHARS = "的了我你他她在就也都要会不这那些个是有和与或把被让给对从到而为以之其么呢吧啊";

    private boolean overlap(String claim, String answer) {
        if (answer == null || answer.isBlank()) return false;
        String n = norm(answer);
        int total = 0, hit = 0;
        for (char c : claim.toCharArray()) {
            if (Character.UnicodeScript.of(c) != Character.UnicodeScript.HAN) continue;
            if (STOP_CHARS.indexOf(c) >= 0) continue;
            total++;
            if (n.indexOf(c) >= 0) hit++;
        }
        return total > 0 && hit * 5 >= total * 3;
    }

    /** 权重最高、但回答里完全没碰到的评分要点。 */
    private String worstMiss(Analysis a) {
        if (a == null || a.misses() == null || a.misses().isEmpty()) return "";
        return a.misses().stream()
                .filter(m -> m.tag() != null && !m.tag().isBlank())
                .max(Comparator.comparingInt(Missing::w))
                .map(Missing::tag).orElse("");
    }

    private static String clip(String s, int n) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }

    private static final String[] R_GOOD = {"行，这个说法我认。", "可以，你讲到了点子上。", "嗯，这个角度是对的。"};
    private static final String[] R_MID = {"嗯，我听到了。", "好，接着往下。", "嗯，先记下。"};
    private static final String[] R_LOW = {"嗯。", "好，先放一放。", "行，我们往下走。"};

    /** 反应只分三档、不跨档乱夸：答得浅不会被夸结构好，答得好不会被敷衍。 */
    public String react(Analysis a, int seed) {
        boolean good = a.cov() >= 0.55 && a.len() >= 80;
        boolean mid = a.cov() >= 0.22 || a.len() >= 45;
        String[] arr = good ? R_GOOD : mid ? R_MID : R_LOW;
        return arr[Math.abs(seed) % arr.length];
    }

    /* ---------------- 取自原话的证据片段 ---------------- */
    public String pickQuote(String text, List<String> kws) {
        if (text == null || text.isBlank()) return "";
        List<String> parts = new ArrayList<>();
        for (String s : QUOTE_SPLIT.split(text)) if (!s.isBlank()) parts.add(s.trim());
        for (String kw : kws) {
            String k = norm(kw);
            for (String seg : parts) {
                if (norm(seg).contains(k)) {
                    return seg.length() > 48 ? seg.substring(0, 48) + "…" : seg;
                }
            }
        }
        String first = parts.isEmpty() ? text.trim() : parts.get(0);
        return first.length() > 40 ? first.substring(0, 40) + "…" : first;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double round2(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
