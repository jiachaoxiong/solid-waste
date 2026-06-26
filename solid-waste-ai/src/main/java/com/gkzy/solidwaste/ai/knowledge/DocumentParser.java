package com.gkzy.solidwaste.ai.knowledge;

import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 文档解析器 —— 使用 Apache Tika 提取 PDF/Word/TXT 文件的纯文本内容
 * 并将长文本按固定大小切分为 chunk
 */
@Slf4j
@Component
public class DocumentParser {

    private final Tika tika = new Tika();

    /** 每个 chunk 的最大字符数 */
    private static final int MAX_CHUNK_SIZE = 500;

    /** chunk 之间的重叠字符数（防止语义断裂） */
    private static final int OVERLAP_SIZE = 100;

    /**
     * 解析上传文件为纯文本
     */
    public String parse(MultipartFile file) throws IOException {
        try {
            return tika.parseToString(file.getInputStream());
        } catch (TikaException e) {
            log.error("文档解析失败: {}", file.getOriginalFilename(), e);
            throw new IOException("文档解析失败，请确认文件格式正确（支持 PDF、Word、TXT）", e);
        }
    }

    /**
     * 将长文本切分为多个 chunk（滑动窗口分割）
     * @param text     原始文本
     * @return chunk 列表
     */
    public List<String> chunk(String text) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return chunks;
        }

        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + MAX_CHUNK_SIZE, text.length());
            // 尽量在句号/换行处断开，避免截断句子
            if (end < text.length()) {
                int breakPoint = text.lastIndexOf("。", end);
                if (breakPoint > start + MAX_CHUNK_SIZE / 2) {
                    end = breakPoint + 1;
                } else {
                    breakPoint = text.lastIndexOf("\n", end);
                    if (breakPoint > start + MAX_CHUNK_SIZE / 2) {
                        end = breakPoint + 1;
                    }
                }
            }
            chunks.add(text.substring(start, end).trim());
            start = end - OVERLAP_SIZE;
            if (start >= text.length()) break;
        }
        return chunks;
    }
}
