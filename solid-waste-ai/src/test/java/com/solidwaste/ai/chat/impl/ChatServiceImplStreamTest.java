package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.chat.ChatStreamEvent;
import com.solidwaste.ai.chat.ChatStreamPlan;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.entity.AiConversation;
import com.solidwaste.ai.mapper.AiConversationMapper;
import com.solidwaste.ai.memory.MybatisChatMemoryRepository;
import com.solidwaste.ai.quota.AiEnterpriseRef;
import com.solidwaste.ai.quota.AiQuotaPort;
import com.solidwaste.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code ChatServiceImpl} <b>流式对话</b>的单元测试（含"用户打断"的完整收尾语义）
 * <p>
 * 与非流式的 {@code ChatServiceImplTest} 分开放：那一批用例验证的是"一问一答 + 落库"，
 * 这一批验证的是<b>流式独有</b>的四个行为 —— 逐片下发、按累计用量记账、被打断时撤销提问、
 * 被打断时不落库。把它们混在一起会让"哪条断言在守护哪个行为"变得模糊。
 * <p>
 * <b>为什么用真实的 {@link ChatClient} + 桩 {@link ChatModel}</b>：
 * {@code ChatClient} 的 fluent 链（{@code prompt().system().user().advisors().stream()}）
 * 用 Mockito 的 deep stub 很难精确匹配，而且那样会绕开真正要验证的框架行为 ——
 * 例如 {@code MessageChatMemoryAdvisor} 在<b>订阅时</b>就写入 user 消息、
 * 在<b>完成时</b>才写入 assistant 消息。这里只把最外层的模型换成桩，
 * 其余（advisor 链、聚合器、取消传播）都是真实实现。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ChatServiceImpl 流式对话")
class ChatServiceImplStreamTest {

    /** 打桩的企业身份：用于验证"流式下用量也要记账" */
    private static final AiEnterpriseRef TENANT =
            new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 100L);

    /** 登录用户ID —— 只有 {@code userId > 0} 才会挂记忆 advisor */
    private static final Long LOGGED_IN_USER = 7L;

    /** 登录用户的记忆会话ID，必须与 {@code AiMemoryKeys.ofUser} 的拼法一致 */
    private static final String CONVERSATION_ID = "user:7";

    @Mock
    private ChatModel chatModel;

    @Mock
    private AiConversationMapper conversationMapper;

    @Mock
    private AiQuotaPort quotaPort;

    @Mock
    private MybatisChatMemoryRepository memoryRepository;

    /** 真实的记忆窗口实现（内存版），用于观察"取消时到底往记忆里写了什么" */
    private ChatMemory chatMemory;

    private ChatServiceImpl service;

    @BeforeEach
    void setUp() {
        // 只用于 {@code resolveModelName()}（落库时记模型名）；部分用例不会走到，故 lenient
        lenient().when(chatModel.getDefaultOptions())
                .thenReturn(OpenAiChatOptions.builder().model("stream-test-model").build());

        chatMemory = MessageWindowChatMemory.builder().maxMessages(10).build();
        ChatClient chatClient = ChatClient.builder(chatModel).build();
        service = new ChatServiceImpl(chatClient, chatModel, conversationMapper, new ObjectMapper(),
                chatMemory, MessageChatMemoryAdvisor.builder(chatMemory).build(),
                quotaPort, memoryRepository);
    }

    @Nested
    @DisplayName("正常完成")
    class NormalCompletion {

        /** 多个增量必须按顺序变成多个 delta 帧，最后恰好一个 done 帧 */
        @Test
        @DisplayName("逐片下发 delta，最后下发 done，并落库拼接后的全文")
        void shouldEmitDeltasThenDoneAndPersistFullAnswer() {
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.just(chunk("危险废物"), chunk("应当", 10, 20), chunk("交由持证单位处置", 10, 20)));

            List<ChatStreamEvent> events = service.stream(service.prepareStream(0L, request("危废怎么处理？")))
                    .collectList().block();

            assertThat(events).isNotNull().hasSize(4);
            assertThat(events.get(0).getType()).isEqualTo(ChatStreamEvent.TYPE_DELTA);
            assertThat(events.get(0).getText()).isEqualTo("危险废物");
            assertThat(events.get(1).getText()).isEqualTo("应当");
            assertThat(events.get(2).getText()).isEqualTo("交由持证单位处置");
            // 最后一帧必须是 done，且带上会话ID（前端靠它续接）
            assertThat(events.get(3).getType()).isEqualTo(ChatStreamEvent.TYPE_DONE);
            assertThat(events.get(3).getSessionId()).isEqualTo("session-stream");
            assertThat(events.get(3).getSources()).isEmpty();

            // 落库的必须是"拼接后的全文"，而不是最后一片
            ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
            verify(conversationMapper).insert(captor.capture());
            assertThat(captor.getValue().getAnswer()).isEqualTo("危险废物应当交由持证单位处置");
            assertThat(captor.getValue().getQuestion()).isEqualTo("危废怎么处理？");
            assertThat(captor.getValue().getModel()).isEqualTo("stream-test-model");
        }

        /**
         * 流式下每帧的 usage 是<b>累计值</b>：必须取最后一帧，而不是把各帧相加。
         * <p>
         * 若有人把实现改成"逐帧累加"，这里会得到 20/40 而不是 10/20 —— 配额会被成倍消耗。
         */
        @Test
        @DisplayName("用量取最后一帧的累计值（不是各帧相加）")
        void shouldRecordCumulativeUsageOfLastChunk() {
            when(quotaPort.resolve(LOGGED_IN_USER)).thenReturn(TENANT);
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.just(chunk("第一片", 5, 5), chunk("第二片", 10, 20)));

            service.stream(service.prepareStream(LOGGED_IN_USER, request("测试用量"))).collectList().block();

            verify(quotaPort).recordUsage(TENANT, 10, 20);
        }

        /**
         * 正常完成时，记忆里应当是完整的一问一答。
         * <p>
         * 这条同时是"取消"用例的对照组：那边只有一条（提问），正是 {@code after} 未执行的结果。
         */
        @Test
        @DisplayName("正常完成时记忆里是一问一答两条")
        void shouldWriteBothUserAndAssistantMessagesToMemory() {
            when(quotaPort.resolve(LOGGED_IN_USER)).thenReturn(TENANT);
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.just(chunk("回答")));

            service.stream(service.prepareStream(LOGGED_IN_USER, request("问题"))).collectList().block();

            assertThat(chatMemory.get(CONVERSATION_ID)).hasSize(2);
            // 正常完成绝不能触发撤销
            verify(memoryRepository, never()).rollbackTrailingUserMessage(anyString(), anyString());
        }

        /** 模型一个字都没返回时：没有 delta，但仍要有 done（前端靠它结束"生成中"状态） */
        @Test
        @DisplayName("模型返回空流时仍下发 done")
        void shouldStillEmitDoneWhenModelProducesNothing() {
            when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.empty());

            List<ChatStreamEvent> events = service.stream(service.prepareStream(0L, request("空回答")))
                    .collectList().block();

            assertThat(events).isNotNull().hasSize(1);
            assertThat(events.get(0).getType()).isEqualTo(ChatStreamEvent.TYPE_DONE);
        }
    }

    @Nested
    @DisplayName("用户打断 / 上游失败")
    class Interrupted {

        /**
         * 打断的核心用例，四件事必须同时成立：
         * <ol>
         *   <li>取消能真的终止流（{@code thenCancel} 之后不再有元素）；</li>
         *   <li>已产生的用量照样记账 —— 否则"问一半就停"是免费额度；</li>
         *   <li>那条提问从记忆里撤销 —— 否则留下"有提问、没回答"的孤立条目；</li>
         *   <li>不落库 —— 半截回答不该进入历史。</li>
         * </ol>
         */
        @Test
        @DisplayName("被取消：记账、撤销提问、不落库")
        void shouldRecordUsageRollbackQuestionAndSkipPersistOnCancel() {
            when(quotaPort.resolve(LOGGED_IN_USER)).thenReturn(TENANT);
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.just(chunk("半截回答", 3, 4)).concatWith(Flux.never()));

            StepVerifier.create(service.stream(service.prepareStream(LOGGED_IN_USER, request("输错的问题"))))
                    .expectNextMatches(event -> ChatStreamEvent.TYPE_DELTA.equals(event.getType()))
                    .thenCancel()
                    .verify();

            verify(quotaPort).recordUsage(TENANT, 3, 4);
            verify(memoryRepository).rollbackTrailingUserMessage(CONVERSATION_ID, "输错的问题");
            verify(conversationMapper, never()).insert(any(AiConversation.class));
        }

        /**
         * 取消时记忆里确实只剩一条 user 消息 —— 这正是"必须撤销"的事实依据。
         * <p>
         * 若哪天有人去掉了撤销逻辑，本用例会通过而 {@code shouldRecord...} 会失败；
         * 反之若有人错误地让 assistant 在取消时也写入记忆，这里会变成 2 条，同样失败。
         */
        @Test
        @DisplayName("取消时记忆里只剩那条提问（assistant 未写入）")
        void shouldLeaveOnlyUserMessageInMemoryWhenCancelled() {
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.just(chunk("半截回答")).concatWith(Flux.never()));

            StepVerifier.create(service.stream(service.prepareStream(LOGGED_IN_USER, request("输错的问题"))))
                    .expectNextCount(1)
                    .thenCancel()
                    .verify();

            assertThat(chatMemory.get(CONVERSATION_ID)).hasSize(1);
        }

        /** 匿名用户没有记忆：取消时不应去碰记忆仓储（也就没有任何东西可撤销） */
        @Test
        @DisplayName("匿名用户取消：不触碰记忆仓储")
        void shouldNotTouchMemoryForAnonymousUser() {
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.just(chunk("片段")).concatWith(Flux.never()));

            StepVerifier.create(service.stream(service.prepareStream(0L, request("匿名提问"))))
                    .expectNextCount(1)
                    .thenCancel()
                    .verify();

            verifyNoInteractions(memoryRepository);
        }

        /**
         * 上游失败与用户取消的后果相同：{@code after} 不会执行、记忆里只剩提问。
         * 因此收尾也必须相同 —— 否则一次模型超时就会给下一轮留下一条孤立提问。
         * <p>
         * <b>为什么用 {@code await()}</b>：错误信号由 {@code MessageChatMemoryAdvisor} 的
         * {@code boundedElastic} 线程投递，而 {@code doFinally} 是在错误传下去<b>之后</b>才执行的。
         * {@code StepVerifier} 一收到错误就返回，此时收尾可能还没跑完 ——
         * 直接 verify 会偶发失败（本用例第一次就是这样红的）。轮询等待才是对"最终一致"的正确断言。
         */
        @Test
        @DisplayName("上游报错：同样撤销提问、不落库")
        void shouldRollbackOnUpstreamError() {
            when(quotaPort.resolve(LOGGED_IN_USER)).thenReturn(TENANT);
            when(chatModel.stream(any(Prompt.class)))
                    .thenReturn(Flux.error(new RuntimeException("模型网关 502")));

            StepVerifier.create(service.stream(service.prepareStream(LOGGED_IN_USER, request("会失败的问题"))))
                    .verifyError(RuntimeException.class);

            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    verify(memoryRepository).rollbackTrailingUserMessage(CONVERSATION_ID, "会失败的问题"));
            verify(conversationMapper, never()).insert(any(AiConversation.class));
        }
    }

    @Nested
    @DisplayName("前置检查")
    class Preflight {

        /**
         * 配额检查必须在 {@link ChatServiceImpl#prepareStream} 里同步抛出，且此时<b>还没调用模型</b>：
         * 控制器只有在这个时机才能返回 {@code Result{code}} 而不是一条空流。
         */
        @Test
        @DisplayName("配额超限：prepareStream 抛业务异常且不产生任何模型调用")
        void shouldThrowBeforeAnyModelCallWhenOverQuota() {
            when(quotaPort.resolve(LOGGED_IN_USER)).thenReturn(TENANT);
            doThrow(new BusinessException("本月 AI 用量已达上限"))
                    .when(quotaPort).assertWithinQuota(TENANT);

            assertThatThrownBy(() -> service.prepareStream(LOGGED_IN_USER, request("还要问")))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("上限");

            // 关键：还没到 stream() 这一步，因此一次付费调用都不会发生。
            // 不用 verifyNoInteractions：ChatClient 在构造默认请求时会读一次
            // getDefaultOptions()（读配置，不出网），那与"是否产生费用"无关
            verify(chatModel, never()).stream(any(Prompt.class));
            verify(chatModel, never()).call(any(Prompt.class));
        }
    }

    // ==================== 测试夹具 ====================

    private ChatRequestDTO request(String question) {
        ChatRequestDTO request = new ChatRequestDTO();
        request.setQuestion(question);
        request.setSessionId("session-stream");
        return request;
    }

    /** 构造一个流式响应帧；{@code promptTokens} 为空时不挂 usage（模拟无用量帧） */
    private ChatResponse chunk(String text) {
        return chunk(text, null, null);
    }

    private ChatResponse chunk(String text, Integer promptTokens, Integer completionTokens) {
        Generation generation = new Generation(new AssistantMessage(text));
        ChatResponseMetadata.Builder metadata = ChatResponseMetadata.builder();
        if (promptTokens != null && completionTokens != null) {
            metadata.usage(new DefaultUsage(promptTokens, completionTokens));
        }
        return ChatResponse.builder()
                .generations(List.of(generation))
                .metadata(metadata.build())
                .build();
    }
}
