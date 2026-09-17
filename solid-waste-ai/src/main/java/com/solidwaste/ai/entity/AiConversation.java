package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 对话记录实体 —— 保存每次智能客服问答的历史记录
 * <p>
 * 每次用户通过 AI 智能客服发起对话时，系统会记录完整的问答内容、
 * 引用的知识库来源、使用的模型等信息，便于后续分析和审计。
 * <p>
 * 注意：不使用逻辑删除（对话记录永久保留），故不继承 BaseEntity。
 * 对话记录独立于知识库文档的生命周期，即使知识库被删除，历史对话仍可追溯。
 *
 * @see com.baomidou.mybatisplus.annotation.IdType 主键自增策略
 */
@Data
@TableName("t_ai_conversation")
public class AiConversation implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键ID（自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户ID（未登录用户为0） */
    private Long userId;

    /** 会话标识（前端生成UUID，用于区分不同会话窗口和历史对话） */
    private String sessionId;

    /** 用户提出的问题 */
    private String question;

    /** AI 生成的回答文本 */
    private String answer;

    /** 引用来源（JSON 数组格式，存储引用的知识库文档片段信息） */
    private String sources;

    /** 生成回答使用的 AI 模型名称（如 deepseek-v4-flash） */
    private String model;

    /** 对话创建时间（由数据库自动填充） */
    private LocalDateTime createTime;
}
