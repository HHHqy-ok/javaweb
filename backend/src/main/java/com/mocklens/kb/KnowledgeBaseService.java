package com.mocklens.kb;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 知识库加载与检索。
 * 知识库是纯数据文件（classpath:kb/knowledge-base.json），启动时一次性读入内存；
 * 检索使用「标题 / 标签 / 核心考点 / 评分关键词」四层命中打分，不依赖向量库即可用。
 */
@Service
public class KnowledgeBaseService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseService.class);

    private final Kb.Data data;
    private final Map<String, Kb.Position> positionMap = new LinkedHashMap<>();
    private final Map<String, Kb.Question> questionMap = new LinkedHashMap<>();
    private final Map<String, List<Kb.Question>> questionsByPos = new LinkedHashMap<>();
    private final Map<String, Kb.Unit> unitMap = new LinkedHashMap<>();

    public KnowledgeBaseService(ObjectMapper mapper,
                                @Value("classpath:kb/knowledge-base.json") Resource resource) throws Exception {
        try (InputStream in = resource.getInputStream()) {
            this.data = mapper.readValue(in, Kb.Data.class);
        }
        for (Kb.Position p : data.positions()) positionMap.put(p.id(), p);
        for (Kb.Question q : data.questions()) {
            questionMap.put(q.id(), q);
            questionsByPos.computeIfAbsent(q.pos(), k -> new ArrayList<>()).add(q);
        }
        for (Kb.Unit u : data.units()) unitMap.put(u.id(), u);
        log.info("知识库已加载：{} 个岗位 / {} 道题 / {} 个知识单元",
                positionMap.size(), questionMap.size(), unitMap.size());
    }

    public Kb.Data data() { return data; }

    public List<Kb.Dim> dims() { return data.dims(); }

    public Map<String, Kb.Cat> cats() { return data.cats(); }

    public List<Kb.BizLine> bizLines() { return data.bizLinesOrEmpty(); }

    public Optional<Kb.BizLine> bizLine(String id) {
        return bizLines().stream().filter(b -> b.id().equals(id)).findFirst();
    }

    /** 岗位是否在该业务线白名单内。业务线不存在时放行，保持向后兼容。 */
    public boolean allows(String bizLineId, String positionId) {
        if (bizLineId == null || bizLineId.isBlank()) return true;
        Kb.BizLine b = bizLine(bizLineId).orElse(null);
        return b == null || b.positions() == null || b.positions().contains(positionId);
    }

    public List<Kb.Position> positions() { return data.positions(); }

    public Optional<Kb.Position> position(String id) {
        return Optional.ofNullable(positionMap.get(id));
    }

    public Optional<Kb.Question> question(String id) {
        return Optional.ofNullable(questionMap.get(id));
    }

    public List<Kb.Question> questions(String pos) {
        return questionsByPos.getOrDefault(pos, List.of());
    }

    public Optional<Kb.Unit> unit(String id) {
        return Optional.ofNullable(unitMap.get(id));
    }

    public List<Kb.Unit> units(String pos) {
        if (pos == null || pos.isBlank()) return data.units();
        return data.units().stream().filter(u -> u.pos().equals(pos)).toList();
    }

    /**
     * 轻量检索：标题 > 标签 > 核心考点 > 关联题目文本。
     * 面向「学生输入一个不会的点，返回该看哪几条知识」这个场景，够用且完全可解释。
     */
    public List<Map<String, Object>> search(String pos, String query, int limit) {
        String q = query == null ? "" : query.trim().toLowerCase();
        List<Kb.Unit> pool = units(pos);
        if (q.isEmpty()) {
            return pool.stream().limit(limit).map(this::brief).toList();
        }
        Set<String> grams = grams(q);
        record Scored(Kb.Unit unit, double score, List<String> why) {}
        List<Scored> scored = new ArrayList<>();
        for (Kb.Unit u : pool) {
            double score = 0;
            List<String> why = new ArrayList<>();
            String title = u.title().toLowerCase();
            if (title.contains(q)) { score += 12; why.add("标题命中"); }
            for (String t : u.tags()) {
                if (q.contains(t.toLowerCase()) || t.toLowerCase().contains(q)) { score += 6; why.add("标签：" + t); }
            }
            StringBuilder body = new StringBuilder();
            u.core().forEach(c -> body.append(c).append(' '));
            String text = body.toString().toLowerCase();
            for (String g : grams) {
                if (title.contains(g)) score += 3;
                if (text.contains(g)) score += 1.5;
                if (u.sample() != null && u.sample().toLowerCase().contains(g)) score += 0.8;
            }
            if (score > 0) scored.add(new Scored(u, score, why));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Scored s : scored.stream().limit(limit).toList()) {
            Map<String, Object> m = brief(s.unit());
            m.put("score", Math.round(s.score() * 10) / 10.0);
            m.put("why", s.why());
            out.add(m);
        }
        return out;
    }

    private Map<String, Object> brief(Kb.Unit u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.id());
        m.put("pos", u.pos());
        m.put("title", u.title());
        m.put("tags", u.tags());
        m.put("core", u.core());
        m.put("linkedQuestions", u.linkedQuestions());
        return m;
    }

    /** 中文按 2-gram 切，英文按空白切，用于粗粒度匹配。 */
    private Set<String> grams(String q) {
        Set<String> set = new LinkedHashSet<>();
        StringBuilder cjk = new StringBuilder();
        for (char c : q.toCharArray()) {
            if (c >= 0x4e00 && c <= 0x9fa5) {
                cjk.append(c);
            } else {
                if (cjk.length() >= 2) {
                    for (int i = 0; i + 1 < cjk.length(); i++) set.add(cjk.substring(i, i + 2));
                }
                cjk.setLength(0);
            }
        }
        if (cjk.length() >= 2) {
            for (int i = 0; i + 1 < cjk.length(); i++) set.add(cjk.substring(i, i + 2));
        }
        for (String w : q.split("[^a-z0-9+#.]+")) {
            if (w.length() >= 2) set.add(w);
        }
        return set;
    }
}
