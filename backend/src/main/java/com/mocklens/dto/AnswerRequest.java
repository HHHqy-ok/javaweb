package com.mocklens.dto;

/** 一轮作答的入参；skip=true 时表示跳过本题。 */
public record AnswerRequest(
        String questionId,
        String text,
        Integer durationMs,
        Integer rate,
        Boolean skip
) {
    public boolean skipped() {
        return Boolean.TRUE.equals(skip);
    }
}
