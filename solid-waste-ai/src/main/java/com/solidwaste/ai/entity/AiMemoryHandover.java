package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 记忆转交审计实体 —— 对应表 t_ai_memory_handover
 * <p>
 * <b>为什么要审计</b>：记忆里可能含企业经营数据（报价、产量、客户名）。
 * 「转交」是把一个人的历史上下文交给另一个人，属于敏感操作 ——
 * 出问题时必须能回答「这条上下文是怎么到他那儿的、谁批的、什么时候、转了多少条」。
 * 没有这张表，转交就是一个无法回溯的黑箱。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>只记用户ID，不记用户名</b>：用户名会改（同一套理由见配额表）。
 *       需要显示名时在查询侧反查，历史行保持不可变。</li>
 *   <li><b>{@code movedMessages} 允许为 0</b>：交出方本来就没有记忆（新员工、从没问过）
 *       也是合法转交，记 0 而不是不记 —— "确实转过、只是没有内容"与"没转过"必须可区分。</li>
 *   <li><b>{@code operatorUserId} 必填</b>：转交不是双方协商就能发生的操作，
 *       必须有明确的操作人（企业管理员），否则审计无意义。</li>
 *   <li><b>不继承 BaseEntity</b>：审计记录只增不改，删一行等于伪造历史。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.mapper.AiMemoryHandoverMapper
 */
@Data
@TableName("t_ai_memory_handover")
public class AiMemoryHandover implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 企业类型（PRODUCER / DISPOSER） */
    private String enterpriseType;

    /** 企业ID */
    private Long enterpriseId;

    /** 交出方用户ID（离职员工） */
    private Long fromUserId;

    /** 接收方用户ID（同企业同事） */
    private Long toUserId;

    /** 实际迁移的消息条数（0 表示对方本来就没有记忆） */
    private Integer movedMessages;

    /** 操作人用户ID（必须是该企业的管理员） */
    private Long operatorUserId;

    /** 转交时间（数据库默认值） */
    private LocalDateTime createTime;
}
