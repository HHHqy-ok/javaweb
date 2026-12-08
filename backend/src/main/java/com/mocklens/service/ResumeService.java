package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 简历解析：把上传的简历文本与本地知识库的能力词表做匹配，
 * 给出「技能命中 → 推荐岗位 → 推荐题目」三步结果，用于一键组卷。
 *
 * 不依赖任何外部分词或大模型：词表来自 knowledge-base.json 里岗位的 jd
 * 与每题评分要点的 kw，因此"匹配"与"评分"用的是同一套术语，口径一致。
 */
@Service
public class ResumeService {

    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final int MAX_CHARS = 20000;
    private static final int TOP_SKILLS = 12;
    private static final int TOP_QUESTIONS = 6;
    private static final int MIN_QUESTIONS = 4;

    /** 拆 jd 词条时跳过的连接字，避免把"与""和"当成关键词。 */
    private static final String JD_SEP = "[\\s/、，,与和及或]+";

    /** 展示技能标签时过滤掉的动作词/虚词——它们出现在评分要点里，但不是"技能"。 */
    private static final Set<String> STOP = Set.of(
            "提升", "优化", "问题", "方案", "场景", "情况", "时候", "因为", "所以", "但是",
            "如果", "需要", "可以", "进行", "实现", "使用", "通过", "以及", "同时", "之后",
            "之前", "过程", "结果", "原因", "处理", "设计", "开发", "什么", "怎么", "如何",
            "为什么", "区别", "理解", "熟悉", "了解", "熟练", "掌握", "负责", "参与", "做过",
            "一次", "一个", "我们", "他们", "好处", "缺点", "优点", "作用", "意义", "影响",
            "数据", "系统", "接口", "功能", "代码", "业务", "内容", "信息", "流程",
            // 岗位扩到 10 个后，这几个泛词几乎每题都出现，留着会把技能标签冲淡
            "分布", "模型", "平台", "队列", "指标", "目标", "用户", "客户", "预算",
            "风险", "成本", "团队", "沟通", "分析", "策略", "活动", "渠道", "页面");

    private final KnowledgeBaseService kb;

    public ResumeService(KnowledgeBaseService kb) {
        this.kb = kb;
    }

    /* ============================================================
       入口
       ============================================================ */

    public Map<String, Object> parse(MultipartFile file) {
        if (file == null || file.isEmpty()) throw ApiException.badRequest("没有收到文件，请重新选择");
        if (file.getSize() > MAX_BYTES) throw ApiException.badRequest("文件超过 5MB，请压缩后再上传");

        String name = file.getOriginalFilename() == null ? "resume" : file.getOriginalFilename();
        String lower = name.toLowerCase(Locale.ROOT);
        String text;
        try {
            byte[] bytes = file.getBytes();
            if (lower.endsWith(".docx")) {
                text = docxText(bytes);
            } else if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv")) {
                text = decode(bytes);
            } else if (lower.endsWith(".pdf")) {
                throw ApiException.badRequest("暂不支持直接解析 PDF：请在 Word 里另存为 .docx，或把正文粘贴到下方的粘贴框");
            } else if (lower.endsWith(".doc")) {
                throw ApiException.badRequest("旧版 .doc 无法解析：请另存为 .docx 后再上传");
            } else {
                throw ApiException.badRequest("仅支持 .docx / .txt / .md，或使用下方的粘贴框");
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.badRequest("文件读取失败：" + e.getMessage());
        }
        return analyze(text, name, file.getSize());
    }

    public Map<String, Object> parseText(String text, String fileName) {
        if (text == null || text.trim().length() < 20) {
            throw ApiException.badRequest("文本太短，至少粘贴 20 个字");
        }
        return analyze(text, fileName == null || fileName.isBlank() ? "粘贴的文本" : fileName, text.length());
    }

    /* ============================================================
       分析：分词表 → 命中 → 岗位打分 → 推荐题目
       ============================================================ */

    private Map<String, Object> analyze(String raw, String fileName, long size) {
        String text = clean(raw);
        String lowerText = text.toLowerCase(Locale.ROOT);

        // 1) 每题的命中关键词（去重），同时汇总成全局技能词频
        Map<String, Integer> freq = new LinkedHashMap<>();
        Map<String, Integer> qHits = new HashMap<>();

        for (Kb.Question q : kb.data().questions()) {
            Set<String> hit = new LinkedHashSet<>();
            for (Kb.Point p : safe(q.points())) {
                for (String kw : safe(p.kw())) {
                    if (isKeyword(kw) && lowerText.contains(kw.toLowerCase(Locale.ROOT))) {
                        hit.add(kw);
                        freq.merge(kw, 1, Integer::sum);
                    }
                }
            }
            if (!hit.isEmpty()) qHits.put(q.id(), hit.size());
        }

        // 2) 各岗位得分：jd 命中权重 3，题目关键词命中权重 1
        List<Map<String, Object>> posScores = new ArrayList<>();
        Map<String, Integer> rawScore = new HashMap<>();
        Map<String, Integer> jdFreq = new LinkedHashMap<>();
        int best = 0;
        for (Kb.Position pos : kb.positions()) {
            int score = 0;
            for (String line : safe(pos.jd())) {
                String whole = line == null ? "" : line.trim();
                if (whole.length() < 2) continue;
                // 整条命中优先：避免 "Spring Boot" 又被拆成 "Spring" + "Boot" 重复计数
                if (lowerText.contains(whole.toLowerCase(Locale.ROOT))) {
                    score += 3;
                    jdFreq.merge(whole, 1, Integer::sum);
                    continue;
                }
                for (String part : whole.split(JD_SEP)) {
                    String t = part.trim();
                    if (t.length() < 2) continue;
                    if (lowerText.contains(t.toLowerCase(Locale.ROOT))) {
                        score += 2;
                        jdFreq.merge(t, 1, Integer::sum);
                    }
                }
            }
            for (Kb.Question q : kb.questions(pos.id())) {
                score += qHits.getOrDefault(q.id(), 0);
            }
            rawScore.put(pos.id(), score);
            best = Math.max(best, score);
        }
        for (Kb.Position pos : kb.positions()) {
            int sc = rawScore.getOrDefault(pos.id(), 0);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", pos.id());
            m.put("name", pos.name());
            m.put("short", pos.shortName());
            m.put("color", pos.color());
            m.put("raw", sc);
            m.put("score", best == 0 ? 0 : Math.round(sc * 100f / best));
            posScores.add(m);
        }
        posScores.sort((a, b) -> Integer.compare((int) b.get("raw"), (int) a.get("raw")));

        String bestPos = posScores.isEmpty() ? null : (String) posScores.get(0).get("id");
        int bestScore = posScores.isEmpty() ? 0 : (int) posScores.get(0).get("raw");

        // 3) 推荐岗位下的题目：按命中关键词数排序，不足 4 题用该岗位题目补齐
        List<Map<String, Object>> recQs = new ArrayList<>();
        if (bestPos != null) {
            List<Kb.Question> pool = new ArrayList<>(kb.questions(bestPos));
            pool.sort(Comparator.comparingInt((Kb.Question q) -> qHits.getOrDefault(q.id(), 0)).reversed());
            for (Kb.Question q : pool) {
                if (recQs.size() >= TOP_QUESTIONS) break;
                int h = qHits.getOrDefault(q.id(), 0);
                if (h == 0 && recQs.size() >= MIN_QUESTIONS) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", q.id());
                m.put("cat", q.cat());
                m.put("level", q.level());
                m.put("q", q.q());
                m.put("hit", h);
                recQs.add(m);
            }
        }

        // 4) 技能标签：岗位 jd 里的词才是"技能名"，排在最前；再用题目关键词补足
        List<Map<String, Object>> skills = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        jdFreq.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .forEach(e -> {
                    if (skills.size() >= 8 || e.getKey().length() > 14) return;
                    if (!used.add(e.getKey())) return;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tag", e.getKey());
                    m.put("count", 1);
                    m.put("from", "jd");
                    skills.add(m);
                });
        freq.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .forEach(e -> {
                    if (skills.size() >= TOP_SKILLS) return;
                    String tag = e.getKey();
                    if (STOP.contains(tag) || used.contains(tag)) return;
                    // 已被更具体的词覆盖：有"并发编程"就不再单列"并发"
                    String low = tag.toLowerCase(Locale.ROOT);
                    if (used.stream().anyMatch(u -> u.toLowerCase(Locale.ROOT).contains(low))) return;
                    used.add(tag);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tag", tag);
                    m.put("count", e.getValue());
                    m.put("from", "kw");
                    skills.add(m);
                });

        Map<String, Object> recommend = new LinkedHashMap<>();
        recommend.put("positionId", bestPos);
        recommend.put("positionName", posScores.isEmpty() ? "—" : posScores.get(0).get("name"));
        recommend.put("questionIds", recQs.stream().map(m -> m.get("id")).toList());
        recommend.put("questions", recQs);
        recommend.put("confident", bestScore >= 6);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fileName", fileName);
        out.put("size", size);
        out.put("chars", text.length());
        out.put("preview", text.length() > 180 ? text.substring(0, 180) + "…" : text);
        out.put("skills", skills);
        out.put("positions", posScores);
        out.put("recommend", recommend);
        out.put("note", bestScore >= 6
                ? "已按简历里出现的技术词匹配到最接近的岗位，推荐题目来自该岗位题库。"
                : "简历里能识别的技术词较少，推荐仅供参考；也可以手动换岗或去题库自己挑题。");
        return out;
    }

    /* ============================================================
       文本处理
       ============================================================ */

    private String clean(String s) {
        String t = s.replace("\r\n", "\n").replace('\r', '\n')
                .replace('\u00A0', ' ')
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        return t.length() > MAX_CHARS ? t.substring(0, MAX_CHARS) : t;
    }

    /** 过滤掉"8""6"这类纯数字与单字，避免误命中。 */
    private boolean isKeyword(String kw) {
        if (kw == null) return false;
        String t = kw.trim();
        if (t.length() < 2) return false;
        return !t.matches("^[0-9.]+$");
    }

    /** UTF-8 优先，解码失败再按 GBK 试一次（中文简历常见）。 */
    private String decode(byte[] bytes) {
        var dec = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return dec.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            try {
                return new String(bytes, Charset.forName("GBK"));
            } catch (Exception ignore) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
    }

    /** .docx 就是一个 zip，正文在 word/document.xml。用 JDK 自带 zip 解，不引额外依赖。 */
    private String docxText(byte[] bytes) {
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (!"word/document.xml".equals(e.getName())) continue;
                String xml = new String(zin.readAllBytes(), StandardCharsets.UTF_8);
                String body = xml
                        .replaceAll("</w:p>", "\n")
                        .replaceAll("<w:br[^>]*/>", "\n")
                        .replaceAll("<w:tab[^>]*/>", " ")
                        .replaceAll("<[^>]+>", "");
                return unescape(body);
            }
        } catch (Exception ex) {
            throw ApiException.badRequest("Word 文件解析失败：" + ex.getMessage());
        }
        throw ApiException.badRequest("这不是有效的 .docx 文件");
    }

    private String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    private static <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
