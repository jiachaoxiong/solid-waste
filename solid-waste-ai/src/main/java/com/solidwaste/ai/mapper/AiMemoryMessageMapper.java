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
}
