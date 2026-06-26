package com.gkzy.solidwaste.ai.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.*;

/**
 * DeepSeek API 实现 —— 通过 HTTP 调用 DeepSeek Chat API
 * API 文档: https://platform.deepseek.com/api-docs
 */
@Slf4j
@Component
public class DeepSeekProvider implements LlmProvider {

    private final String apiKey;
    private final String baseUrl;
    private final String modelName;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    /** DeepSeek 默认值通过配置文件注入，支持环境变量覆盖 */
    public DeepSeekProvider(
            @Value("${deepseek.api-key}") String apiKey,
            @Value("${deepseek.base-url:https://api.deepseek.com}") String baseUrl,
            @Value("${deepseek.model:deepseek-chat}") String modelName) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.modelName = modelName;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String chat(String systemPrompt, String userMessage) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        messages.add(Map.of("role", "user", "content", userMessage));
        return callDeepSeek(messages);
    }

    @Override
    public String chatWithContext(String systemPrompt, String userMessage, List<ContextDoc> context) {
        // 将检索到的上下文拼入系统提示词
        StringBuilder ctxBuilder = new StringBuilder();
        ctxBuilder.append(systemPrompt).append("\n\n---\n");
        ctxBuilder.append("【参考知识库内容】（请基于以下内容回答，如无法从内容中找到答案请如实告知）\n\n");
        for (int i = 0; i < context.size(); i++) {
            ContextDoc doc = context.get(i);
            ctxBuilder.append("[").append(i + 1).append("] ")
                      .append(doc.content()).append("\n（来源：").append(doc.source()).append("）\n\n");
        }

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", ctxBuilder.toString()));
        messages.add(Map.of("role", "user", "content", userMessage));
        return callDeepSeek(messages);
    }

    @Override
    public float[] embed(String text) {
        // 调用 DeepSeek Embedding API（如不支持，降级用通义千问 Embedding）
        // 一期简化：将文本转为字符串后，由 Redis 端自行处理哈希
        throw new UnsupportedOperationException("DeepSeek暂不支持Embedding，请使用EmbeddingService中配置的备用方案");
    }

    /** 实际调用 DeepSeek Chat API */
    private String callDeepSeek(List<Map<String, String>> messages) {
        try {
            Map<String, Object> requestBody = new LinkedHashMap<>();
            requestBody.put("model", modelName);
            requestBody.put("messages", messages);
            requestBody.put("temperature", 0.7);
            requestBody.put("max_tokens", 2048);
            requestBody.put("stream", false);

            String json = objectMapper.writeValueAsString(requestBody);
            Request request = new Request.Builder()
                    .url(baseUrl + "/v1/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(json, MediaType.parse("application/json")))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String errBody = response.body() != null ? response.body().string() : "无响应体";
                    log.error("DeepSeek API 调用失败: {} {}", response.code(), errBody);
                    throw new RuntimeException("AI 服务暂时不可用，请稍后重试");
                }
                String respBody = response.body().string();
                DeepSeekResponse dsResp = objectMapper.readValue(respBody, DeepSeekResponse.class);
                return dsResp.getChoices().get(0).getMessage().getContent();
            }
        } catch (IOException e) {
            log.error("DeepSeek API 网络异常", e);
            throw new RuntimeException("AI 服务网络异常，请稍后重试");
        }
    }

    /** DeepSeek 响应 JSON 映射 */
    @Data
    private static class DeepSeekResponse {
        private List<Choice> choices;
    }

    @Data
    private static class Choice {
        private Message message;
    }

    @Data
    private static class Message {
        private String content;
    }
}
