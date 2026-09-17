package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.entity.AiConversation;
import com.solidwaste.ai.mapper.AiConversationMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * ChatServiceImpl 单元测试 —— 测试 AI 智能客服的 RAG 对话流程
 * <p>
 * 使用 Mockito RETURNS_DEEP_STUBS 模拟 ChatClient fluent API 链。
 * 注意：Spring AI 1.0.0-M6 的 fluent API 包含 advisors() 等复杂重载方法，
 * DEEP_STUBS 难以精确匹配，因此只测试核心调用路径（无知识库过滤场景）。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ChatServiceImpl 单元测试")
class ChatServiceImplTest {

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private ChatClient chatClient;

    @Mock
    private AiConversationMapper conversationMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ChatServiceImpl chatService;

    @BeforeEach
    void setUp() {
        chatService = new ChatServiceImpl(chatClient, conversationMapper, objectMapper);
    }

    @Nested
    @DisplayName("智能客服对话 chat()")
    class ChatMethod {

        /**
         * 测试：无知识库过滤时正常返回回答并验证对话记录正确保存
         */
        @Test
        @DisplayName("全局检索对话 - 无知识库过滤时正常返回")
        void shouldChatWithoutKbId() {
            ChatRequestDTO request = buildRequest("什么是固废分类？", "session-001", null);

            ChatResponse mockResponse = mockChatResponse("固废分类包括工业固废、建筑垃圾、生活垃圾和危险废物四大类。");
            when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse())
                    .thenReturn(mockResponse);

            ChatResponseVO result = chatService.chat(1L, request);

            assertThat(result).isNotNull();
            assertThat(result.getAnswer()).contains("固废分类");
            assertThat(result.getSessionId()).isEqualTo("session-001");

            ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
            verify(conversationMapper, times(1)).insert(captor.capture());
            AiConversation saved = captor.getValue();
            assertThat(saved.getUserId()).isEqualTo(1L);
            assertThat(saved.getQuestion()).isEqualTo("什么是固废分类？");
            assertThat(saved.getModel()).isEqualTo("deepseek-v4-flash");
        }

        /**
         * 测试：匿名用户（userId=0）对话正常返回
         */
        @Test
        @DisplayName("匿名用户对话 - userId=0 时正常返回")
        void shouldChatForAnonymousUser() {
            ChatRequestDTO request = buildRequest("如何使用平台？", "anon-session", null);

            ChatResponse mockResponse = mockChatResponse("您可以在平台上发布固废信息...");
            when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse())
                    .thenReturn(mockResponse);

            ChatResponseVO result = chatService.chat(0L, request);

            assertThat(result).isNotNull();

            ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
            verify(conversationMapper).insert(captor.capture());
            assertThat(captor.getValue().getUserId()).isEqualTo(0L);
        }
    }

    // ==================== 辅助方法 ====================

    private ChatRequestDTO buildRequest(String question, String sessionId, Long kbId) {
        ChatRequestDTO request = new ChatRequestDTO();
        request.setQuestion(question);
        request.setSessionId(sessionId);
        request.setKbId(kbId);
        return request;
    }

    /**
     * 构建 Mock ChatResponse，使用 Spring AI 公开 API 确保版本兼容性
     */
    private ChatResponse mockChatResponse(String answerText) {
        ChatResponse response = mock(ChatResponse.class);
        Generation generation = mock(Generation.class);
        org.springframework.ai.chat.messages.AssistantMessage message =
                mock(org.springframework.ai.chat.messages.AssistantMessage.class);

        when(message.getText()).thenReturn(answerText);
        when(generation.getOutput()).thenReturn(message);
        // ChatGenerationMetadata 用于 extractSources() 方法
        when(generation.getMetadata()).thenReturn(mock(ChatGenerationMetadata.class));
        when(response.getResult()).thenReturn(generation);
        when(response.getResults()).thenReturn(java.util.List.of(generation));

        return response;
    }
}
