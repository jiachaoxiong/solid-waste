package com.solidwaste.ai.memory;

import com.solidwaste.ai.entity.AiMemoryMessage;
import com.solidwaste.ai.mapper.AiMemoryMessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 MySQL 的对话记忆仓储 —— {@link ChatMemoryRepository} 的 MyBatis 实现
 * <p>
 * <b>为什么不用框架自带的 {@code JdbcChatMemoryRepository}</b>：它需要额外引入
 * {@code spring-ai-starter-model-chat-memory-repository-jdbc}（本项目当前离线构建、
 * 依赖固定），而本工程的数据访问栈本来就是 MyBatis-Plus。自己实现这个接口只有四个方法，
 * 与既有 Mapper 约定一致，也便于把"排序必须稳定""转交要原子"这类约束写进 SQL。
 * <p>
 * <b>与 {@code MessageWindowChatMemory} 的分工</b>：本类只负责"存取全部/最近 N 条"，
 * 窗口裁剪（{@code ai.memory.max-messages}）由 {@code MessageWindowChatMemory} 在内存里做。
 * 因此窗口之外的旧消息<b>不会被删除</b>，仍留在库里可查、可被转交。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>时间正序</b>：SQL 用 {@code ORDER BY id DESC LIMIT n} 取最近 N 条（倒序），
 *       本类再反转成时间正序返回。{@code MessageChatMemoryAdvisor} 依赖顺序拼接上下文，
 *       顺序错了模型就答错，而且这类错误只在偶发顺序下出现、极难复现。</li>
 *   <li><b>为什么用自增 id 排序而不是 create_time</b>：同一毫秒内写入的两条消息，
 *       按时间排序结果不稳定（MySQL 不保证并列值的顺序）。</li>
 *   <li><b>{@code saveAll} 是"整体替换"语义</b>（与 {@code InMemoryChatMemoryRepository} 一致）：
 *       先删该会话全部消息、再按序插入。删除与插入放在同一个事务里 ——
 *       否则删除成功而插入失败会留下"记忆被清空"的假象，而这种数据损坏没有任何报错。</li>
 *   <li><b>只落 USER / ASSISTANT / SYSTEM 三类</b>：{@code TOOL} 消息（function calling 的
 *       工具调用与返回）无法从纯文本还原成框架对象（需要 toolCallId 等结构），
 *       强行存成文本再读回来会构造出"引用了一个不存在调用"的畸形消息。
 *       没有文本内容的消息（如只有工具调用的 assistant 消息）同样跳过。</li>
 *   <li><b>读到的脏行只会被跳过、不会抛异常</b>：一条 {@code message_type} 无法识别的历史行
 *       不应该让用户完全无法提问；跳过并告警，同时不影响其余上下文。</li>
 *   <li><b>不做逻辑删除</b>：记忆是流水，删一行会让转交审计里的 {@code moved_messages}
 *       与实际条数对不上账。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.mapper.AiMemoryMessageMapper
 */
@Repository
public class MybatisChatMemoryRepository implements ChatMemoryRepository {

    private static final Logger log = LoggerFactory.getLogger(MybatisChatMemoryRepository.class);

    private final AiMemoryMessageMapper memoryMessageMapper;

    /**
     * 单次读取的消息上限。
     * <p>
     * 与窗口长度（{@code ai.memory.max-messages}）分开配置：窗口是"拼进提示词多少条"（影响 token 费用），
     * 这里是"一次从库里捞多少条"（影响查询开销）。留出余量是因为窗口化在内存中进行，
     * 需要先取回足够的候选。
     */
    private final int maxPersistedMessages;

    public MybatisChatMemoryRepository(AiMemoryMessageMapper memoryMessageMapper,
                                       @Value("${ai.memory.max-persisted:50}") int maxPersistedMessages) {
        this.memoryMessageMapper = memoryMessageMapper;
        this.maxPersistedMessages = maxPersistedMessages > 0 ? maxPersistedMessages : 50;
    }

    @Override
    public List<String> findConversationIds() {
        return memoryMessageMapper.selectConversationIds();
    }

    @Override
    public List<Message> findByConversationId(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return List.of();
        }
        List<AiMemoryMessage> rows = memoryMessageMapper.selectLatestByConversationId(conversationId, maxPersistedMessages);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        // SQL 取的是"最近 N 条"（倒序），这里反转回时间正序
        List<Message> messages = new ArrayList<>(rows.size());
        for (int i = rows.size() - 1; i >= 0; i--) {
            Message message = toMessage(rows.get(i));
            if (message != null) {
                messages.add(message);
            }
        }
        return messages;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveAll(String conversationId, List<Message> messages) {
        if (conversationId == null || conversationId.isBlank()) {
            return;
        }
        // 整体替换：与 InMemoryChatMemoryRepository#saveAll 语义一致（框架每次都会把
        // "窗口内的完整历史"交过来，而不是增量）；删除与插入必须同事务，见类注释。
        memoryMessageMapper.deleteByConversationId(conversationId);
        if (messages == null || messages.isEmpty()) {
            return;
        }
        for (Message message : messages) {
            AiMemoryMessage row = toRow(conversationId, message);
            if (row != null) {
                memoryMessageMapper.insert(row);
            }
        }
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return;
        }
        memoryMessageMapper.deleteByConversationId(conversationId);
    }

    /**
     * 数据库行 → 框架消息对象
     *
     * @return {@code null} 表示该行无法还原（类型未知 / 无内容 / 工具消息），调用方跳过
     */
    private Message toMessage(AiMemoryMessage row) {
        String text = row.getContent();
        if (text == null || text.isEmpty()) {
            return null;
        }
        String type = row.getMessageType();
        if (type == null) {
            log.warn("AI 记忆行缺少消息类型，已跳过：id={}", row.getId());
            return null;
        }
        try {
            MessageType messageType = MessageType.valueOf(type);
            return switch (messageType) {
                case USER -> new UserMessage(text);
                case ASSISTANT -> new AssistantMessage(text);
                case SYSTEM -> new SystemMessage(text);
                // TOOL 消息无法从文本还原（需要 toolCallId 等结构），刻意跳过
                default -> {
                    log.warn("AI 记忆行类型暂不支持还原，已跳过：id={}, type={}", row.getId(), type);
                    yield null;
                }
            };
        } catch (IllegalArgumentException e) {
            log.warn("AI 记忆行消息类型无法识别，已跳过：id={}, type={}", row.getId(), type);
            return null;
        }
    }

    /**
     * 框架消息对象 → 数据库行
     *
     * @return {@code null} 表示该消息不落库（无文本内容 / 工具消息），调用方跳过
     */
    private AiMemoryMessage toRow(String conversationId, Message message) {
        if (message == null) {
            return null;
        }
        String text = message.getText();
        if (text == null || text.isEmpty()) {
            return null;
        }
        MessageType messageType = message.getMessageType();
        if (messageType == null) {
            return null;
        }
        AiMemoryMessage row = new AiMemoryMessage();
        row.setConversationId(conversationId);
        row.setMessageType(messageType.name());
        row.setContent(text);
        return row;
    }
}
