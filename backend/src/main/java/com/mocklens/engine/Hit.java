package com.mocklens.engine;

import java.util.List;

/** 命中的评分要点。 */
public record Hit(String tag, int w, List<String> kws) {}
