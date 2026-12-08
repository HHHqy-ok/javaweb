package com.mocklens.web;

import com.mocklens.common.ApiException;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 题库中心接口：按岗位 / 题型 / 关键词筛题，单题给出评分要点与知识单元骨架。
 * 与 /api/kb/units（知识单元检索）互补：一个从「题」进，一个从「知识点」进。
 */
@RestController
@RequestMapping("/api/kb")
public class KnowledgeController {

    private final KnowledgeBaseService kb;

    public KnowledgeController(KnowledgeBaseService kb) {
        this.kb = kb;
    }

    @GetMapping("/questions")
    public List<Map<String, Object>> questions(@RequestParam(required = false) String pos,
                                               @RequestParam(required = false) String cat,
                                               @RequestParam(required = false) String kw) {
        String key = kw == null ? "" : kw.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Kb.Question q : kb.data().questions()) {
            if (pos != null && !pos.isBlank() && !pos.equals(q.pos())) continue;
            if (cat != null && !cat.isBlank() && !cat.equals(q.cat())) continue;
            if (!key.isEmpty()) {
                StringBuilder hay = new StringBuilder(q.q().toLowerCase());
                // 换问法也要能被搜到，否则搜「线程数」找不到那道问法里带这个词的题
                q.asks().forEach(a -> hay.append(' ').append(a.toLowerCase()));
                kb.unit(q.ref()).ifPresent(u -> {
                    hay.append(' ').append(u.title().toLowerCase());
                    u.tags().forEach(t -> hay.append(' ').append(t.toLowerCase()));
                });
                if (!hay.toString().contains(key)) continue;
            }
            out.add(brief(q));
        }
        return out;
    }

    @GetMapping("/questions/{id}")
    public Map<String, Object> detail(@PathVariable String id) {
        Kb.Question q = kb.question(id)
                .orElseThrow(() -> ApiException.notFound("题目不存在：" + id));
        Map<String, Object> m = brief(q);
        List<String> pointTags = new ArrayList<>();
        if (q.points() != null) q.points().forEach(p -> pointTags.add(p.tag()));
        m.put("pointTags", pointTags);
        Map<String, Object> fq = new LinkedHashMap<>();
        if (q.fq() != null) {
            fq.put("hint", q.fq().hint());
            fq.put("deep", q.fq().deep());
            fq.put("edge", q.fq().edge());
        }
        m.put("followUps", fq);
        kb.unit(q.ref()).ifPresent(u -> {
            Map<String, Object> unit = new LinkedHashMap<>();
            unit.put("id", u.id());
            unit.put("title", u.title());
            unit.put("tags", u.tags());
            unit.put("core", u.core());
            unit.put("sample", u.sample());
            unit.put("fail", u.fail());
            unit.put("next", u.next());
            m.put("unit", unit);
        });
        return m;
    }

    private Map<String, Object> brief(Kb.Question q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", q.id());
        m.put("pos", q.pos());
        m.put("cat", q.cat());
        m.put("level", q.level());
        m.put("q", q.q());
        // 同一考点的全部问法：第 0 条是原题干，其余是换角度问法
        m.put("asks", q.asks());
        m.put("askCount", q.asks().size());
        m.put("ref", q.ref());
        m.put("pointCount", q.points() == null ? 0 : q.points().size());
        m.put("unitTitle", kb.unit(q.ref()).map(Kb.Unit::title).orElse(""));
        m.put("tags", kb.unit(q.ref()).map(Kb.Unit::tags).orElse(List.of()));
        return m;
    }
}
