package com.gkzy.solidwaste.ai.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;

/**
 * 文本向量化服务 —— 将文本转为浮点向量用于语义检索
 * 一期实现：调用通义千问 text-embedding-v3 API
 * 降级方案：使用简化哈希（关键词匹配兜底）
 */
@Slf4j
@Service
public class EmbeddingService {

    private final String apiKey;
    private final String model;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private static final int EMBEDDING_DIM = 1024; // text-embedding-v3 维度

    public EmbeddingService(
            @Value("${embedding.qwen.api-key}") String apiKey,
            @Value("${embedding.qwen.model:text-embedding-v3}") String model) {
        this.apiKey = apiKey;
        this.model = model;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 对单个文本进行向量化
     */
    public float[] embed(String text) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("input", text);

            String json = objectMapper.writeValueAsString(body);
            Request request = new Request.Builder()
                    .url("https://dashscope.aliyuncs.com/compatible-mode/v1/embeddings")
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(json, MediaType.parse("application/json")))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    log.warn("Embedding API 调用失败，使用降级方案: {}", response.code());
                    return fallbackEmbed(text);
                }
                String resp = response.body().string();
                Map<String, Object> result = objectMapper.readValue(resp, Map.class);
                List<Map<String, Object>> data = (List<Map<String, Object>>) result.get("data");
                List<Double> embedding = (List<Double>) data.get(0).get("embedding");
                float[] vec = new float[embedding.size()];
                for (int i = 0; i < embedding.size(); i++) {
                    vec[i] = embedding.get(i).floatValue();
                }
                return vec;
            }
        } catch (IOException e) {
            log.warn("Embedding API 网络异常，使用降级方案", e);
            return fallbackEmbed(text);
        }
    }

    /**
     * 降级方案：简单哈希向量（确保相同文本产生相同向量）
     * 实际部署后应替换为真实的 Embedding API
     */
    public float[] fallbackEmbed(String text) {
        float[] vec = new float[EMBEDDING_DIM];
        int hash = text.hashCode();
        for (int i = 0; i < EMBEDDING_DIM; i++) {
            vec[i] = (float) Math.sin(hash * (i + 1) * 0.001);
        }
        // 归一化
        double sum = 0;
        for (float v : vec) sum += v * v;
        double norm = Math.sqrt(sum);
        if (norm > 0) {
            for (int i = 0; i < vec.length; i++) vec[i] /= norm;
        }
        return vec;
    }
}
