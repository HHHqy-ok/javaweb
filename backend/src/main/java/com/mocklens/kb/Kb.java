package com.mocklens.kb;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * 本地知识库的领域模型。
 * 一个 JSON 文件同时承载「岗位能力模型 + 题库评分要点 + 知识单元」，
 * 服务端只读加载，修改知识库不需要改代码。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Kb {

    public record Meta(String name, String version, String build, String desc, Map<String, Integer> count) {}

    public record Dim(String key, String name, String en, String desc) {}

    public record Cat(String name, String color) {}

    /**
     * 业务线：同一套引擎服务不同使用场景。
     * positions 为可用的岗位白名单，defaultLevel/defaultCount 是该线的推荐默认值。
     */
    public record BizLine(String id, String name, String tag, String color, String icon,
                          String desc, List<String> positions, String defaultLevel,
                          Integer defaultCount, String scene, String kpi) {}

    /** group 用于首页分组：技术研发 / 数据 · 产品 · 设计 / 运营 · 市场 · 职能 */
    public record Position(
            String id, String name,
            @JsonProperty("short") String shortName,
            String tag, String color, String salary, String intro,
            String group,
            Map<String, Double> weight, List<String> jd, Map<String, String> caliber) {}

    public record Point(String tag, int w, List<String> kw) {}

    public record Bonus(String tag, int w, List<String> kw) {}

    public record Fq(String hint, String deep, String edge) {
        public String of(String type) {
            if (type == null) return "能再具体一点吗？";
            return switch (type) {
                case "hint" -> hint;
                case "deep" -> deep;
                case "edge" -> edge;
                default -> "能再具体一点吗？";
            };
        }
    }

    /**
     * variants：同一考点、不同切入角度的换问法（0–2 条）。
     * 面试时按场次稳定选一条来问，题库里可以逐条切换查看——同一道题不再只有一个面孔。
     */
    public record Question(String id, String pos, String cat, int level, String ref, String q,
                           List<Point> points, List<Bonus> bonus, Fq fq,
                           List<String> variants) {

        /** 全部可用问法：第 0 条恒为原题干。 */
        public List<String> asks() {
            List<String> out = new java.util.ArrayList<>();
            out.add(q);
            if (variants != null) {
                for (String v : variants) if (v != null && !v.isBlank()) out.add(v);
            }
            return out;
        }

        /** 按种子（一般是场次 id）稳定挑一种问法：同一场刷新不变，不同场换说法。 */
        public String askFor(String seed) {
            List<String> all = asks();
            if (all.size() == 1 || seed == null || seed.isBlank()) return q;
            int h = (seed + "|" + id).hashCode();
            return all.get(Math.floorMod(h, all.size()));
        }
    }

    public record LinkedQuestion(String id, String cat, int level, String q) {}

    public record Unit(String id, String pos, String title, List<String> tags, List<String> core,
                       String sample, List<String> fail, List<String> next,
                       List<LinkedQuestion> linkedQuestions) {}

    public record Data(Meta meta, List<Dim> dims, Map<String, Cat> cats,
                       List<Position> positions, List<Question> questions, List<Unit> units,
                       List<BizLine> bizLines) {
        public List<BizLine> bizLinesOrEmpty() {
            return bizLines == null ? List.of() : bizLines;
        }
    }
}
