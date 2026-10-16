package com.solidwaste.ai.memory;

import com.solidwaste.ai.entity.AiMemoryMessage;
import com.solidwaste.ai.mapper.AiMemoryMessageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code MybatisChatMemoryRepository} 单元测试 —— 记忆落库的读写契约
 * <p>
 * <b>为什么这个类必须单独测</b>：它是"AI 记不记得上一轮"的唯一数据通路，
 * 而且有几个只在特定数据形态下才暴露的坑：
 * <ul>
 *   <li><b>顺序</b>：SQL 用 {@code DESC LIMIT} 取最近 N 条，读回来必须反转成时间正序。
 *       顺序错一次，模型看到的上下文就是错的（问与答颠倒），而这类错误不会抛异常；</li>
 *   <li><b>{@code saveAll} 是"整体替换"而非追加</b>：漏掉删除会让同一轮问答被反复追加，
 *       记忆迅速膨胀、token 费用随之失控；</li>
 *   <li><b>无法还原的行必须被跳过而不是抛异常</b>：一条 {@code message_type} 无法识别的历史行
 *       （例如以后框架新增了消息类型）不该让用户彻底问不了问题。</li>
 * </ul>
 * <p>
 * <b>完全离线</b>：Mapper 全打桩，不连数据库。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("MybatisChatMemoryRepository 记忆落库读写")
class MybatisChatMemoryRepositoryTest {

    private static final String CONVERSATION_ID = "user:5";

    @Mock
    private AiMemoryMessageMapper memoryMessageMapper;

    private MybatisChatMemoryRepository repository;

    @BeforeEach
    void setUp() {
        repository = new MybatisChatMemoryRepository(memoryMessageMapper, 50);
    }

    // ------------------------------------------------------------------ 桩数据

    /** 一行记忆消息；id 同时代表顺序 */
    private AiMemoryMessage row(long id, String type, String content) {
        AiMemoryMessage message = new AiMemoryMessage();
        message.setId(id);
        message.setConversationId(CONVERSATION_ID);
        message.setMessageType(type);
        message.setContent(content);
        return message;
    }

    // ================================================================== 读取

    @Nested
    @DisplayName("读取 findByConversationId()")
    class Find {

        @Test
        @DisplayName("SQL 返回倒序（最近 N 条），读回来必须反转成时间正序")
        void shouldReturnChronologicalOrder() {
            // SQL 是 ORDER BY id DESC LIMIT n：先给最新的
            when(memoryMessageMapper.selectLatestByConversationId(CONVERSATION_ID, 50))
                    .thenReturn(List.of(
                            row(3L, "ASSISTANT", "回答一"),
                            row(2L, "USER", "问题一"),
                            row(1L, "SYSTEM", "系统提示词")));

            List<Message> messages = repository.findByConversationId(CONVERSATION_ID);

            // 顺序错了模型会看到"先回答、再提问"，而且不会报任何错
            assertThat(messages).extracting(Message::getText)
                    .containsExactly("系统提示词", "问题一", "回答一");
            assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
            assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
            assertThat(messages.get(2)).isInstanceOf(AssistantMessage.class);
        }

        @Test
        @DisplayName("读取上限取自构造参数（≤0 时回退 50）")
        void shouldPassConfiguredLimit() {
            MybatisChatMemoryRepository custom = new MybatisChatMemoryRepository(memoryMessageMapper, 7);
            when(memoryMessageMapper.selectLatestByConversationId(CONVERSATION_ID, 7)).thenReturn(List.of());
            custom.findByConversationId(CONVERSATION_ID);
            verify(memoryMessageMapper).selectLatestByConversationId(CONVERSATION_ID, 7);

            // 配置写错（0/负数）时不能把 LIMIT 0 传给 SQL —— 那会读回"永远没有记忆"
            MybatisChatMemoryRepository fallback = new MybatisChatMemoryRepository(memoryMessageMapper, -1);
            when(memoryMessageMapper.selectLatestByConversationId(CONVERSATION_ID, 50)).thenReturn(List.of());
            fallback.findByConversationId(CONVERSATION_ID);
            verify(memoryMessageMapper, times(2)).selectLatestByConversationId(eq(CONVERSATION_ID), anyInt());
        }

        @Test
        @DisplayName("会话ID为空 → 返回空列表，且不查库")
        void shouldNotQueryForBlankConversationId() {
            assertThat(repository.findByConversationId(null)).isEmpty();
            assertThat(repository.findByConversationId("  ")).isEmpty();

            verifyNoInteractions(memoryMessageMapper);
        }

        @Test
        @DisplayName("库里没有消息 → 空列表（不是 null）")
        void shouldReturnEmptyWhenNoRows() {
            when(memoryMessageMapper.selectLatestByConversationId(CONVERSATION_ID, 50)).thenReturn(List.of());

            assertThat(repository.findByConversationId(CONVERSATION_ID)).isEmpty();
        }

        @Test
        @DisplayName("无法还原的行被跳过：未知类型 / 空内容 / TOOL 消息")
        void shouldSkipUnsupportedRows() {
            when(memoryMessageMapper.selectLatestByConversationId(CONVERSATION_ID, 50))
                    .thenReturn(List.of(
                            row(5L, "TOOL", "{\"result\":1}"),
                            row(4L, "ASSISTANT", "回答一"),
                            row(3L, null, "缺少类型"),
                            row(2L, "AI_THINKING", "以后框架新增的类型"),
                            row(1L, "USER", "问题一")));

            List<Message> messages = repository.findByConversationId(CONVERSATION_ID);

            // 一条坏数据不该让用户彻底问不了问题；也不能因此丢掉其余上下文
            assertThat(messages).extracting(Message::getText).containsExactly("问题一", "回答一");
        }

        @Test
        @DisplayName("空内容行被跳过（NOT NULL 只保证不是 NULL，不保证非空串）")
        void shouldSkipBlankContent() {
            when(memoryMessageMapper.selectLatestByConversationId(CONVERSATION_ID, 50))
                    .thenReturn(List.of(row(2L, "ASSISTANT", ""), row(1L, "USER", "问题一")));

            assertThat(repository.findByConversationId(CONVERSATION_ID))
                    .extracting(Message::getText).containsExactly("问题一");
        }
    }

    // ================================================================== 写入

    @Nested
    @DisplayName("写入 saveAll()")
    class SaveAll {

        @Test
        @DisplayName("整体替换：先清空该会话，再按时间顺序插入")
        void shouldReplaceConversation() {
            repository.saveAll(CONVERSATION_ID, List.of(
                    new SystemMessage("系统提示词"),
                    new UserMessage("问题一"),
                    new AssistantMessage("回答一")));

            // 漏掉删除 → 每轮问答都被追加，记忆与 token 费用一起失控
            verify(memoryMessageMapper).deleteByConversationId(CONVERSATION_ID);

            ArgumentCaptor<AiMemoryMessage> captor = ArgumentCaptor.forClass(AiMemoryMessage.class);
            verify(memoryMessageMapper, times(3)).insert(captor.capture());
            assertThat(captor.getAllValues())
                    .extracting(AiMemoryMessage::getMessageType)
                    .containsExactly("SYSTEM", "USER", "ASSISTANT");
            assertThat(captor.getAllValues())
                    .extracting(AiMemoryMessage::getContent)
                    .containsExactly("系统提示词", "问题一", "回答一");
            // 会话ID必须是服务端拼的那个（user:<userId>），不能是前端传来的 sessionId
            assertThat(captor.getAllValues())
                    .extracting(AiMemoryMessage::getConversationId)
                    .containsOnly(CONVERSATION_ID);
        }

        @Test
        @DisplayName("传空列表 = 清空该会话（不是「什么都不做」）")
        void shouldClearOnEmptyList() {
            repository.saveAll(CONVERSATION_ID, List.of());

            verify(memoryMessageMapper).deleteByConversationId(CONVERSATION_ID);
            verify(memoryMessageMapper, never()).insert(any(AiMemoryMessage.class));
        }

        @Test
        @DisplayName("没有文本内容的消息不落库（只有工具调用的 assistant 消息）")
        void shouldSkipMessagesWithoutText() {
            // AssistantMessage 可以只带 toolCalls 而没有文本
            AssistantMessage toolCallOnly = AssistantMessage.builder().content("").build();

            repository.saveAll(CONVERSATION_ID, List.of(new UserMessage("问题一"), toolCallOnly));

            ArgumentCaptor<AiMemoryMessage> captor = ArgumentCaptor.forClass(AiMemoryMessage.class);
            verify(memoryMessageMapper, times(1)).insert(captor.capture());
            assertThat(captor.getValue().getContent()).isEqualTo("问题一");
        }

        @Test
        @DisplayName("会话ID为空 → 不写任何东西（避免把记忆写到「公共」键上）")
        void shouldIgnoreBlankConversationId() {
            repository.saveAll(" ", List.of(new UserMessage("问题一")));

            verifyNoInteractions(memoryMessageMapper);
        }
    }

    // ================================================================== 删除/列举

    @Nested
    @DisplayName("删除与列举")
    class DeleteAndList {

        @Test
        @DisplayName("deleteByConversationId 透传；会话ID为空时不查库")
        void shouldDeleteConversation() {
            repository.deleteByConversationId(CONVERSATION_ID);
            verify(memoryMessageMapper).deleteByConversationId(CONVERSATION_ID);

            repository.deleteByConversationId(null);
            // 只调用了一次（null 那次被拦住，没有变成 DELETE FROM ... WHERE conversation_id = NULL）
            verify(memoryMessageMapper, times(1)).deleteByConversationId(anyString());
        }

        @Test
        @DisplayName("findConversationIds 透传 Mapper 结果")
        void shouldListConversationIds() {
            when(memoryMessageMapper.selectConversationIds()).thenReturn(List.of("user:1", "user:2"));

            assertThat(repository.findConversationIds()).containsExactly("user:1", "user:2");
        }
    }
}
