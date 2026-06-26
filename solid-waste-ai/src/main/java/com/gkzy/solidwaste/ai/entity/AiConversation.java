package com.gkzy.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 对话记录实体 —— 保存每次智能客服问答的历史记录
 * 注意：不使用逻辑删除（对话记录永久保留），故不继承 BaseEntity
 */
@Data
@TableName("t_ai_conversation")
public class AiConversation implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户ID */
    private Long userId;

    /** 会话标识（前端生成UUID，区分不同会话） */
    private String sessionId;

    /** 用户问题 */
    private String question;

    /** AI 回答 */
    private String answer;

    /** 引用来源（JSON数组） */
    private String sources;

    /** 使用的模型 */
    private String model;

    /** 创建时间 */
    private LocalDateTime createTime;
}
