package com.mocklens.llm;

/**
 * 一次一问一答的文本补全接口。
 * 抽成接口是为了测试时能塞假实现，不必真连外网。
 */
public interface LlmClient {

    /** 配置齐了没；没齐就不用发请求。 */
    boolean available();

    /**
     * @param system 系统提示词（面试官人设与输出格式约束）
     * @param user   本次要处理的具体内容
     * @return 模型返回的正文（可能是一段 JSON 字符串）
     * @throws Exception 网络、超时、鉴权、返回体异常一律抛出，由调用方决定是否兜底
     */
    String chat(String system, String user) throws Exception;
}
