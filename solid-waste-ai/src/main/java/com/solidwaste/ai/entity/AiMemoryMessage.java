package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 多轮记忆消息实体 —— 对应表 t_ai_memory_message
 * <p>
 * <b>为什么落库</b>：多轮记忆原本放在进程内存（{@code InMemoryChatMemoryRepository}）里，
 * 重启即丢、多实例不共享，也无法实现「离职员工记忆转交」——
 * 转交本质上是把一个人的历史上下文交给另一个人，前提是这份上下文能被查到、能被改写。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>排序必须用自增 {@code id}，不能用 {@code create_time}</b>：
 *       同一毫秒内写入的两条消息用时间排序结果不稳定，而 ask/answer 顺序错一次，
 *       模型看到的上下文就是错的（且这类错误只在偶发顺序下出现，极难复现）。</li>
 *   <li><b>{@code conversationId} 是记忆的所有权标识</b>，当前由
 *       {@code ChatServiceImpl} 拼成 {@code user:<userId>}。转交 = 把整段
 *       {@code conversation_id} 从一个人改成另一个人（单条 UPDATE 原子完成），
 *       所以它<b>不是</b>前端传来的 sessionId —— 那样任何客户端都能改别人的记忆。</li>
 *   <li><b>{@code messageType} 存字符串而不是枚举序号</b>：库里能直接读懂，
 *       且以后框架新增消息类型时不会因为序号位移而把历史消息解释成另一种角色。</li>
 *   <li><b>不继承 BaseEntity</b>：记忆是流水，没有逻辑删除列
 *       （{@code deleted} 会让"转交了多少条"与审计对不上账），
 *       与 {@code AiConversation} 同样是独立实体的先例。</li>
 *   <li><b>时间字段依赖数据库默认值</b>：{@code create_time} 由 DDL 的
 *       DEFAULT CURRENT_TIMESTAMP 维护，插入时不显式赋值。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.mapper.AiMemoryMessageMapper
 * @see com.solidwaste.ai.memory.MybatisChatMemoryRepository
 */
@Data
@TableName("t_ai_memory_message")
public class AiMemoryMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（同时是消息顺序） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 会话ID（当前为 user:&lt;userId&gt;，即记忆按人私有） */
    private String conversationId;

    /** 消息类型（USER / ASSISTANT / SYSTEM / TOOL） */
    private String messageType;

    /** 消息内容 */
    private String content;

    /** 创建时间（数据库默认值） */
    private LocalDateTime createTime;
}
