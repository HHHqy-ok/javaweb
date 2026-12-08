package com.mocklens.web;

import com.mocklens.kb.KnowledgeBaseService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 岗位模型、能力维度、知识库检索。前端首屏一次拉全，之后不再请求。 */
@RestController
@RequestMapping("/api")
public class MetaController {

    private final KnowledgeBaseService kb;

    public MetaController(KnowledgeBaseService kb) {
        this.kb = kb;
    }

    @GetMapping("/meta")
    public Map<String, Object> meta() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", kb.data().meta().version());
        m.put("dims", kb.dims());
        m.put("cats", kb.cats());
        m.put("positions", kb.positions());
        m.put("stats", kb.data().meta().count());
        return m;
    }

    @GetMapping("/kb/units")
    public List<com.mocklens.kb.Kb.Unit> units(@RequestParam(required = false) String pos) {
        return kb.units(pos);
    }

    @GetMapping("/kb/units/{id}")
    public com.mocklens.kb.Kb.Unit unit(@PathVariable String id) {
        return kb.unit(id).orElseThrow(() -> com.mocklens.common.ApiException.notFound("知识条目不存在：" + id));
    }

    @GetMapping("/kb/search")
    public List<Map<String, Object>> search(@RequestParam String q,
                                            @RequestParam(required = false) String pos,
                                            @RequestParam(defaultValue = "5") int limit) {
        return kb.search(pos, q, Math.max(1, Math.min(20, limit)));
    }
}
