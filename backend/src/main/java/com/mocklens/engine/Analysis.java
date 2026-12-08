package com.mocklens.engine;

import java.util.List;

/** 一次作答的结构化分析结果；报告里的每个数字都能追回到这里。 */
public record Analysis(
        int len,
        double cov,
        int jdHit,
        int mech,
        int bound,
        int contrast,
        int nums,
        int avgSent,
        List<Hit> hits,
        List<Missing> misses,
        List<String> bonus,
        int logic,
        int depth,
        int expr,
        int match,
        int tech,
        int filler,
        int struct,
        String quote,
        Integer rate
) {
    public List<String> hitTags() {
        return hits.stream().map(Hit::tag).toList();
    }

    public List<String> missTags() {
        return misses.stream().map(Missing::tag).toList();
    }
}
