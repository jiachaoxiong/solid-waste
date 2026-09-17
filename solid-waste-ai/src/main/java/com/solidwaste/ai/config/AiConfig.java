package com.solidwaste.ai.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.DocumentTransformer;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.redis.RedisVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.JedisPooled;

/**
 * Spring AI 配置 —— 多模型支持（DeepSeek Chat + 通义千问 Embedding）+ RAG 管道
 *
 * - DeepSeek：通过 spring.ai.openai.* 自动配置（OpenAiChatModel）
 * - 通义千问 Embedding：手动创建 OpenAiEmbeddingModel（读取自定义配置）
 * - Redis VectorStore：手动创建 RedisVectorStore Bean（连接 Docker Redis Stack 端口 16379）
 */
@Configuration
public class AiConfig {

    /** 通义千问 Embedding 配置（独立于 DeepSeek 的 API Key 和 Base URL） */
    @Value("${spring.ai.embedding.qwen.api-key}")
    private String qwenApiKey;

    @Value("${spring.ai.embedding.qwen.base-url}")
    private String qwenBaseUrl;

    @Value("${spring.ai.embedding.qwen.model:text-embedding-v3}")
    private String qwenModel;

    /**
     * 通义千问 Embedding API（手动创建，不干扰 DeepSeek 的自动配置）
     */
    @Bean
    public OpenAiApi qwenEmbeddingApi() {
        return OpenAiApi.builder()
                .baseUrl(qwenBaseUrl)
                .apiKey(qwenApiKey)
                .build();
    }

    /**
     * 通义千问 EmbeddingModel —— 用于文档向量化和问题向量化
     */
    @Bean
    public EmbeddingModel embeddingModel(OpenAiApi qwenEmbeddingApi) {
        return new OpenAiEmbeddingModel(qwenEmbeddingApi,
                MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder()
                        .model(qwenModel)
                        .build());
    }

    /**
     * Redis Stack 向量存储 —— 持久化到 Docker Redis Stack（端口 16379）
     * 手动创建 RedisVectorStore（绕过自动配置，直接使用 JedisPooled）
     */
    @Bean
    public VectorStore vectorStore(EmbeddingModel embeddingModel) {
        JedisPooled jedisPooled = new JedisPooled("localhost", 16379);
        return RedisVectorStore.builder(jedisPooled, embeddingModel)
                .indexName("solid-waste-rag")
                .prefix("kb:")
                .initializeSchema(true)
                // 注册元数据字段，使 kb_id/doc_id/filename 可过滤检索
                .metadataFields(
                        RedisVectorStore.MetadataField.numeric("kb_id"),
                        RedisVectorStore.MetadataField.numeric("doc_id"),
                        RedisVectorStore.MetadataField.tag("filename")
                )
                .build();
    }

    /**
     * 文档分段器 —— 替代手写的 DocumentParser.chunk()
     * chunkSize=500, overlap=100
     */
    @Bean
    public DocumentTransformer textSplitter() {
        return TokenTextSplitter.builder()
                .withChunkSize(500)
                .withMinChunkSizeChars(100)
                .withMinChunkLengthToEmbed(10)
                .withMaxNumChunks(10000)
                .withKeepSeparator(true)
                .build();
    }

    /**
     * ChatClient —— 预配置 RAG 管道（QuestionAnswerAdvisor 自动处理 检索+增强+生成）
     * ChatModel 由 Spring AI 自动注入（DeepSeek OpenAiChatModel）
     */
    @Bean
    public ChatClient chatClient(ChatModel chatModel, VectorStore vectorStore) {
        return ChatClient.builder(chatModel)
                .defaultAdvisors(
                        QuestionAnswerAdvisor.builder(vectorStore)
                                .searchRequest(SearchRequest.builder().topK(3).build())
                                .build()
                )
                .build();
    }
}
