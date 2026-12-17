package com.mocklens.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** 开始一场面试的入参。questionIds 非空时按指定题目组卷（题库中心/收藏/弱项专练）。 */
public record StartRequest(
        @NotBlank(message = "必须选择岗位") String positionId,
        String level,
        Integer count,
        String mode,
        List<String> questionIds,
        String bizLine,
        String source
) {
    public String levelOrDefault() {
        return (level == null || level.isBlank()) ? "standard" : level;
    }

    public String modeOrDefault() {
        return (mode == null || mode.isBlank()) ? "text" : mode;
    }

    public String bizLineOrDefault() {
        return (bizLine == null || bizLine.isBlank()) ? "personal" : bizLine;
    }

    public String sourceOrDefault() {
        return (source == null || source.isBlank()) ? "manual" : source;
    }

    /** 题量：缺省 6，夹在 1–10 之间；指定题目时以实际选中的题数为准。 */
    public int countOrDefault() {
        if (count == null) return 6;
        return Math.max(1, Math.min(10, count));
    }
}
