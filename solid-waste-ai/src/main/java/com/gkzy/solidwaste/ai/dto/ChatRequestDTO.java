package com.gkzy.solidwaste.ai.dto;

import lombok.Data;

/**
 * AI 智能客服聊天请求 DTO —— 用户发起对话时的请求参数
 */
@Data
public class ChatRequestDTO {
    /** 用户问题 */
    private String question;
    /** 会话标识（前端生成，用于区分不同会话窗口） */
    private String sessionId;
    /** 知识库ID（可选，指定则在特定知识库范围内检索） */
    private Long kbId;
}
