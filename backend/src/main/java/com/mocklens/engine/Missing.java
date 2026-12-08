package com.mocklens.engine;

/** 未命中的评分要点，直接对应报告里的“缺失要点”。 */
public record Missing(String tag, int w) {}
