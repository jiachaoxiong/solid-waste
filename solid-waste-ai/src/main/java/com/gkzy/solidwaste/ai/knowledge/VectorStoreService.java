package com.gkzy.solidwaste.ai.knowledge;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Redis 向量存储服务 —— 基于 Redis 的 KNN 向量搜索
 * 使用简化的余弦相似度计算实现向量检索
 *
 * 存储格式：
 *   Key: kb:{kbId}:doc:{docId}:chunk:{chunkIdx}
 *   Hash Fields: vec(二进制向量) | text(原始文本) | doc_id | chunk_idx | filename
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VectorStoreService {

    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 存储一个文档 chunk 的向量
     */
    public void storeVector(Long kbId, Long docId, String filename, int chunkIdx, String text, float[] vector) {
        String key = buildKey(kbId, docId, chunkIdx);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("vec", floatsToBytes(vector));
        fields.put("text", text);
        fields.put("doc_id", docId.toString());
        fields.put("chunk_idx", String.valueOf(chunkIdx));
        fields.put("filename", filename);
        redisTemplate.opsForHash().putAll(key, fields);
        // 设置 TTL（30天过期，避免无限增长）
        redisTemplate.expire(key, 30, java.util.concurrent.TimeUnit.DAYS);
    }

    /**
     * 向量相似度检索 —— 返回 Top-K 相关文档片段
     * 使用余弦相似度 + Java Stream 排序（一期简化实现，后续可升级为 Redis Stack FT.SEARCH）
     */
    public List<SearchResult> search(Long kbId, float[] queryVector, int topK) {
        // 1. 获取该知识库下所有 chunk key
        Set<String> keys = redisTemplate.keys(buildPattern(kbId));
        if (keys == null || keys.isEmpty()) return Collections.emptyList();

        List<SearchResult> results = new ArrayList<>();
        for (String key : keys) {
            Map<Object, Object> fields = redisTemplate.opsForHash().entries(key);
            if (fields.isEmpty()) continue;

            byte[] vecBytes = (byte[]) fields.get("vec");
            if (vecBytes == null) continue;

            float[] storedVec = bytesToFloats(vecBytes);
            double similarity = cosineSimilarity(queryVector, storedVec);

            results.add(new SearchResult(
                    (String) fields.get("text"),
                    (String) fields.get("filename"),
                    Integer.parseInt((String) fields.get("chunk_idx")),
                    similarity
            ));
        }

        // 2. 按相似度降序排序，取 Top-K
        results.sort((a, b) -> Double.compare(b.similarity, a.similarity));
        return results.stream().limit(topK).collect(Collectors.toList());
    }

    /**
     * 删除知识库下所有向量（重新上传时使用）
     */
    public void deleteByKbId(Long kbId) {
        Set<String> keys = redisTemplate.keys(buildPattern(kbId));
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    /** 向量检索结果 —— 使用 final class 代替 record（Lombok 1.18.30 兼容） */
    public static final class SearchResult {
        private final String text;
        private final String filename;
        private final int chunkIdx;
        private final double similarity;

        public SearchResult(String text, String filename, int chunkIdx, double similarity) {
            this.text = text;
            this.filename = filename;
            this.chunkIdx = chunkIdx;
            this.similarity = similarity;
        }

        public String text() { return text; }
        public String filename() { return filename; }
        public int chunkIdx() { return chunkIdx; }
        public double similarity() { return similarity; }
    }

    // --- 私有方法 ---

    private String buildKey(Long kbId, Long docId, int chunkIdx) {
        return String.format("kb:%d:doc:%d:chunk:%d", kbId, docId, chunkIdx);
    }

    private String buildPattern(Long kbId) {
        return String.format("kb:%d:*", kbId);
    }

    /** float[] → byte[] */
    private byte[] floatsToBytes(float[] floats) {
        ByteBuffer buffer = ByteBuffer.allocate(floats.length * Float.BYTES);
        buffer.asFloatBuffer().put(floats);
        return buffer.array();
    }

    /** byte[] → float[] */
    private float[] bytesToFloats(byte[] bytes) {
        FloatBuffer buffer = ByteBuffer.wrap(bytes).asFloatBuffer();
        float[] floats = new float[buffer.remaining()];
        buffer.get(floats);
        return floats;
    }

    /** 余弦相似度 */
    private double cosineSimilarity(float[] a, float[] b) {
        double dot = 0, normA = 0, normB = 0;
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) return 0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
