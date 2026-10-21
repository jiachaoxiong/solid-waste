package com.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.ai.entity.AiMemoryMessage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * AI 记忆消息 Mapper —— 操作 t_ai_memory_message 表
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>排序一律 {@code ORDER BY id}</b>（自增主键），不用 {@code create_time}：
 *       同毫秒内两条消息的时间排序不稳定，而 ask/answer 顺序错了模型就答错。</li>
 *   <li><b>{@link #updateConversationId} 是转交的核心，必须是单条 UPDATE</b>：
 *       先查出来再逐条改会在中途失败时留下"一半在甲、一半在乙"的裂缝状态 ——
 *       上下文被腰斩，且没有任何地方能看出发生过什么。单条 UPDATE 要么全成、要么全不成。</li>
 *   <li><b>{@link #selectLatestByConversationId} 用 DESC + LIMIT 取最近 N 条</b>：
 *       记忆按窗口拼接，取全部行在长期使用后会越来越慢；
 *       返回时由调用方反转成正序（SQL 里没有"末尾 N 条正序"的写法）。</li>
 *   <li><b>没有 {@code @TableLogic}</b>：{@code AiMemoryMessage} 不继承 BaseEntity，
 *       本表也不做逻辑删除 —— 删行会让转交审计里的 {@code moved_messages} 对不上账。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.memory.MybatisChatMemoryRepository 唯一调用方
 */
@Mapper
public interface AiMemoryMessageMapper extends BaseMapper<AiMemoryMessage> {

    /**
     * 取某会话最近 N 条消息（倒序返回，调用方负责反转成时间正序）
     *
     * @param conversationId 会话ID（当前为 user:&lt;userId&gt;）
     * @param limit          最多取多少条；必须为正数，否则 LIMIT 会报语法错
     */
    @Select("SELECT id, conversation_id, message_type, content, create_time "
            + "FROM t_ai_memory_message WHERE conversation_id = #{conversationId} "
            + "ORDER BY id DESC LIMIT #{limit}")
    List<AiMemoryMessage> selectLatestByConversationId(@Param("conversationId") String conversationId,
                                                       @Param("limit") int limit);

    /** 统计某会话的消息条数（转交审计要记录"实际搬走了多少条"，含 0 的情况） */
    @Select("SELECT COUNT(*) FROM t_ai_memory_message WHERE conversation_id = #{conversationId}")
    long countByConversationId(@Param("conversationId") String conversationId);

    /** 列出所有会话ID（{@code ChatMemoryRepository#findConversationIds} 用） */
    @Select("SELECT DISTINCT conversation_id FROM t_ai_memory_message")
    List<String> selectConversationIds();

    /**
     * 把一整段会话整体改挂到另一个会话ID下（记忆转交）
     * <p>
     * 这是"转交"唯一的写操作，原子完成；返回受影响行数即实际搬走的消息条数
     * （交出方本来没有记忆时返回 0，属于合法结果，不是错误）。
     *
     * @param from 交出方的会话ID
     * @param to   接收方的会话ID
     */
    @Update("UPDATE t_ai_memory_message SET conversation_id = #{to} WHERE conversation_id = #{from}")
    int updateConversationId(@Param("from") String from, @Param("to") String to);

    /** 删除某会话的全部消息（"一键清空记忆"与 {@code saveAll} 的重写语义都用它） */
    @Delete("DELETE FROM t_ai_memory_message WHERE conversation_id = #{conversationId}")
    int deleteByConversationId(@Param("conversationId") String conversationId);

    /**
     * 撤销某会话中最后一条内容匹配的 user 消息（用户中止回答时用）
     * <p>
     * <b>为什么需要它</b>：{@code MessageChatMemoryAdvisor#before} 在<b>订阅时</b>就把本轮提问
     * 写进记忆，而写回答的 {@code after} 挂在流式聚合器的 {@code doOnComplete} 上 ——
     * 用户点"停止"导致订阅被取消时 {@code after} 不会执行，于是记忆里留下一条
     * 「有提问、没回答」的孤立条目。下一轮模型会对着它作答，上下文直接被带偏。
     * <p>
     * <b>为什么带 {@code content} 条件而不是只删"最后一条 user 消息"</b>：
     * 同一用户可能并发发起两次提问（两个标签页），只按"最后一条"删会误删别人的提问；
     * 加上内容匹配后，删掉的一定是"内容与本轮问题相同"的那条。
     * 极端情况下并发两次相同问题会删到另一条 —— 内容一致，对上下文无实质影响。
     * <p>
     * <b>为什么用 {@code ORDER BY id DESC LIMIT 1}</b>：MySQL 的
     * {@code DELETE ... ORDER BY ... LIMIT} 是单语句原子操作，不会出现
     * "先查后删"之间被并发插入挤掉的窗口。{@code id} 是自增主键，
     * 与读消息时的排序口径（{@code ORDER BY id}）一致。
     *
     * @param conversationId 会话ID（当前为 {@code user:<userId>}）
     * @param content        本轮提问原文；必须与落库时<b>完全一致</b>（记忆里存的就是原文）
     * @return 实际删除的行数：0 表示没找到（如匿名用户、或消息已被窗口挤出）
     */
    @Delete("DELETE FROM t_ai_memory_message WHERE conversation_id = #{conversationId} "
            + "AND message_type = 'USER' AND content = #{content} ORDER BY id DESC LIMIT 1")
    int deleteTrailingUserMessage(@Param("conversationId") String conversationId,
                                  @Param("content") String content);
}
