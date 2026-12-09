package com.mocklens.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 思考开关的取值解析。
 * 坑在于 YAML 会把不加引号的 off/on 解析成布尔，绑到 String 上变成 "false"/"true"，
 * 所以不能只认字面上的 off/on。
 */
class OpenAiCompatClientTest {

    @Test
    @DisplayName("关闭类写法：off / false / no / disabled 都算关")
    void offVariants() {
        for (String v : new String[]{"off", "OFF", "false", "no", "disabled", " false "}) {
            assertFalse(OpenAiCompatClient.thinkingOn(v), v + " 应判为关闭");
        }
    }

    @Test
    @DisplayName("开启类写法：on / true / yes / enabled 都算开")
    void onVariants() {
        for (String v : new String[]{"on", "ON", "true", "yes", "enabled", "true "}) {
            assertTrue(OpenAiCompatClient.thinkingOn(v), v + " 应判为开启");
        }
    }

    @Test
    @DisplayName("auto 与 null 不当作开启（auto 走的是不传该字段的分支）")
    void autoAndNull() {
        assertFalse(OpenAiCompatClient.thinkingOn("auto"));
        assertFalse(OpenAiCompatClient.thinkingOn(null));
    }
}
