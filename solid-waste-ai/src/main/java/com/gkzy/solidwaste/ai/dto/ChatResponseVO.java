package com.gkzy.solidwaste.ai.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * AI 智能客服聊天响应 VO —— 返回给前端的对话结果（包含引用来源）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatResponseVO {
    /** AI 回答文本 */
    private String answer;
    /** 知识库引用来源列表 */
    private List<SourceVO> sources;
    /** 会话标识 */
    private String sessionId;

    /**
     * 知识库引用来源条目 —— 展示回答引用了哪个文档的哪个片段
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SourceVO {
        /** 来源文件名 */
        private String filename;
        /** 引用文本片段（截取前100字） */
        private String chunkText;
        /** 相似度得分 */
        private Double similarity;
    }
}
