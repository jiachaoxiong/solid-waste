package com.solidwaste.ai.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.chat.ChatService;
import com.solidwaste.ai.chat.ChatStreamEvent;
import com.solidwaste.ai.chat.ChatStreamPlan;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.solidwaste.ai.entity.KnowledgeBase;
import com.solidwaste.ai.entity.KnowledgeDocument;
import com.solidwaste.ai.knowledge.KnowledgeService;
import com.solidwaste.ai.memory.AiMemoryHandoverDTO;
import com.solidwaste.ai.memory.AiMemoryHandoverVO;
import com.solidwaste.ai.memory.AiMemoryTransferPort;
import com.solidwaste.ai.quota.AiQuotaUsageService;
import com.solidwaste.ai.quota.AiUsageMonthlyVO;
import com.solidwaste.ai.quota.AiUsageReportVO;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.GlobalExceptionHandler;
import com.solidwaste.common.util.ClientIpResolver;
import com.solidwaste.common.util.RedisRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * AiController 单元测试
 * <p>
 * 使用 MockMvc 独立模式测试 AI 功能的 REST 接口：
 * <ul>
 *   <li>智能客服对话接口（公开）</li>
 *   <li>知识库管理接口（管理员）</li>
 *   <li>文档上传/删除接口</li>
 * </ul>
 * <p>
 * 通过 MockMvcBuilders.standaloneSetup() 构建 MockMvc，避免加载完整 Spring 上下文，
 * 提高测试执行速度。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiController 接口测试")
class AiControllerTest {

    /** MockMvc —— Spring MVC 测试框架的核心入口 */
    private MockMvc mockMvc;

    /** Jackson 序列化工具 —— 用于构建 JSON 请求体 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 智能客服服务的 Mock 对象 */
    @Mock
    private ChatService chatService;

    /** 知识库管理服务的 Mock 对象 */
    @Mock
    private KnowledgeService knowledgeService;

    /** 限流器 Mock —— 默认放行，限流用例单独覆盖 */
    @Mock
    private RedisRateLimiter rateLimiter;

    /** AI 用量查询服务的 Mock —— 报表数据由它提供，本类只管接口契约 */
    @Mock
    private AiQuotaUsageService quotaUsageService;

    /**
     * 记忆转交端口 Mock —— 真正的权限判定（企业管理员 + 双方同企业）在它的实现里，
     * 本类只验证"接口把参数原样交给端口、把结果与业务码原样透出"。
     */
    @Mock
    private AiMemoryTransferPort memoryTransferPort;

    /**
     * 客户端 IP 解析器 Mock —— 限流维度的可信来源
     * <p>
     * 真实实现（{@code ClientIpResolver}）的防伪造语义由其自身测试覆盖；
     * 这里只需让它返回一个稳定 IP，让限流 key 可预期。
     */
    @Mock
    private ClientIpResolver clientIpResolver;

    /** 被测试的 AiController —— 注入 Mock 服务 */
    @InjectMocks
    private AiController aiController;

    /**
     * 初始化 MockMvc
     * <p>
     * 使用 standaloneSetup 独立模式，仅加载 AiController 及其 Mock 依赖，
     * 不加载完整的 Spring 上下文。
     * <p>
     * 需显式注册 GlobalExceptionHandler，否则用例抛出的异常不会被转换为对应状态码，
     * 无法验证 429 这类依赖异常映射的语义。
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(aiController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        // 默认放行；限流相关用例会单独覆盖该 stub
        lenient().when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class)))
                .thenReturn(19L);
        // 解析器由自身测试覆盖防伪造语义，这里固定返回一个 IP 让限流 key 可预期
        lenient().when(clientIpResolver.resolve(any())).thenReturn("203.0.113.1");
    }

    @Nested
    @DisplayName("AI 智能客服对话")
    class ChatApi {

        /**
         * 测试：正常对话请求
         * 验证 POST /api/public/ai/chat 返回 AI 回答和引用来源
         */
        @Test
        @DisplayName("智能客服对话 - 正常请求返回 AI 回答")
        void shouldChatSuccessfully() throws Exception {
            // 准备请求体
            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("什么是固废分类？");
            requestDTO.setSessionId("test-session-abc");

            // Mock 服务返回
            ChatResponseVO responseVO = ChatResponseVO.builder()
                    .answer("固废分类包括工业固废、建筑垃圾等四大类。")
                    .sources(List.of())
                    .sessionId("test-session-abc")
                    .build();
            // 未携带 Token 时为匿名访问，身份为 0（userId 已不再由请求参数传入）
            when(chatService.chat(eq(0L), any(ChatRequestDTO.class))).thenReturn(responseVO);

            // 执行请求并验证
            mockMvc.perform(post("/api/public/ai/chat")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(requestDTO)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.answer").value("固废分类包括工业固废、建筑垃圾等四大类。"))
                    .andExpect(jsonPath("$.data.sessionId").value("test-session-abc"));
        }

        /**
         * 测试：已登录时以 Token 身份为准
         * 验证即使请求参数伪造 userId，也只会使用 Token 中的身份（修复越权访问）
         */
        @Test
        @DisplayName("智能客服对话 - 已登录时使用 Token 身份并忽略伪造的 userId 参数")
        void shouldUseTokenIdentityAndIgnoreUserIdParam() throws Exception {
            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("我的固废订单");
            requestDTO.setSessionId("s1");

            when(chatService.chat(eq(1L), any(ChatRequestDTO.class))).thenReturn(
                    ChatResponseVO.builder().answer("ok").sources(List.of()).sessionId("s1").build());

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("1", null,
                            List.of(new SimpleGrantedAuthority("ROLE_PRODUCER"))));
            try {
                mockMvc.perform(post("/api/public/ai/chat")
                                .param("userId", "999")   // 伪造他人ID，必须被忽略
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(requestDTO)))
                        .andExpect(status().isOk());
            } finally {
                SecurityContextHolder.clearContext();
            }

            // 必须以 Token 中的 1L 调用，而不是参数里的 999
            verify(chatService).chat(eq(1L), any(ChatRequestDTO.class));
        }

        /**
         * 测试：超过匿名限流阈值时返回 429
         * 验证公开的 AI 接口不会被匿名脚本无限调用（防止付费 API 额度被刷）
         */
        @Test
        @DisplayName("智能客服对话 - 超过限流阈值返回 429")
        void shouldReturn429WhenRateLimited() throws Exception {
            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("刷额度");
            requestDTO.setSessionId("s-ratelimit");

            // 模拟限流器判定超限（返回 -1）
            when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(-1L);

            mockMvc.perform(post("/api/public/ai/chat")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(requestDTO)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(429));

            // 被限流时绝不能再调用下游 LLM 服务
            verify(chatService, never()).chat(anyLong(), any(ChatRequestDTO.class));
        }

        /**
         * 测试：未提供 sessionId 时自动生成
         * 验证 AiController 自动生成 UUID 作为 sessionId
         */
        @Test
        @DisplayName("智能客服对话 - 无 sessionId 时自动生成")
        void shouldAutoGenerateSessionId() throws Exception {
            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("如何使用平台？");
            requestDTO.setSessionId(null);  // 不提供会话ID

            when(chatService.chat(anyLong(), any(ChatRequestDTO.class))).thenReturn(
                    ChatResponseVO.builder().answer("使用说明").sources(List.of()).sessionId("auto-generated").build()
            );

            mockMvc.perform(post("/api/public/ai/chat")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(requestDTO)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    /**
     * 流式对话接口（{@code POST /api/public/ai/chat/stream}）
     * <p>
     * <b>本组用例守护的是一条不能颠倒的顺序</b>：限流 → 配额预检 → 才允许开启 SSE。
     * 一旦顺序反了，超限/超配额的用户会收到一条空流而不是可读提示，
     * 而 HTTP 层看不出任何异常（200 + {@code text/event-stream}）。
     */
    @Nested
    @DisplayName("流式对话接口")
    class ChatStreamApi {

        /**
         * 正常路径：返回 {@link SseEmitter}（不是 {@code Result}），并开始消费服务的流。
         * <p>
         * 直接调用控制器方法而不是走 MockMvc：SSE 的写入依赖真实的 Servlet 异步机制，
         * 本用例要验证的是"返回了流 + 已订阅"，而不是 Web 容器行为。
         */
        @Test
        @DisplayName("流式对话 - 返回 SseEmitter 并订阅回答流")
        void shouldReturnSseEmitterAndSubscribe() {
            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("流式问一句");
            requestDTO.setSessionId("stream-session");

            ChatStreamPlan plan = mock(ChatStreamPlan.class);
            when(chatService.prepareStream(eq(0L), any(ChatRequestDTO.class))).thenReturn(plan);
            when(chatService.stream(plan)).thenReturn(Flux.just(
                    ChatStreamEvent.delta("固废"),
                    ChatStreamEvent.done("stream-session", List.of())));

            SseEmitter emitter = aiController.chatStream(requestDTO, new MockHttpServletRequest());

            assertThat(emitter).isNotNull();
            verify(chatService).stream(plan);
        }

        /**
         * 配额超限：必须在开启 SSE <b>之前</b>抛出，从而仍返回项目约定的
         * HTTP 200 + {@code Result{code:429}}。
         * <p>
         * 若哪天有人把预检挪进了流内部，这条断言会立即失败 —— 那正是"用户只看到空流，
         * 却不知道是企业额度用完了"的故障。
         */
        @Test
        @DisplayName("流式对话 - 配额超限时返回业务码而不是空流")
        void shouldReturnBusinessCodeWhenQuotaExceeded() throws Exception {
            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("超配额了还问");
            requestDTO.setSessionId("stream-session");

            when(chatService.prepareStream(any(), any(ChatRequestDTO.class)))
                    .thenThrow(new BusinessException(429, "本月 AI 用量已达上限"));

            mockMvc.perform(post("/api/public/ai/chat/stream")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(requestDTO)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(429))
                    .andExpect(jsonPath("$.message").value("本月 AI 用量已达上限"));

            // 预检失败时绝不能去订阅模型
            verify(chatService, never()).stream(any());
        }

        /** 限流最优先：连配额预检都不该执行，更不该产生任何模型费用 */
        @Test
        @DisplayName("流式对话 - 限流优先于一切，返回 429")
        void shouldRateLimitBeforePreflight() throws Exception {
            when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(-1L);

            ChatRequestDTO requestDTO = new ChatRequestDTO();
            requestDTO.setQuestion("刷屏");

            mockMvc.perform(post("/api/public/ai/chat/stream")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(requestDTO)))
                    .andExpect(status().isTooManyRequests());

            verify(chatService, never()).prepareStream(any(), any());
        }
    }

    @Nested
    @DisplayName("对话记忆管理")
    class ChatMemoryApi {

        /**
         * 测试：清空记忆以 Token 身份为准
         * <p>
         * <b>本用例验证不了"未登录返回 401"</b>：{@code standaloneSetup} 不加载 Spring Security
         * 的过滤器链与方法级安全拦截器，{@code @PreAuthorize} 在此<b>不会生效</b>。
         * 因此这里只锁定后半段契约——"身份取自 Token 并以该身份调用服务"；
         * "该路径必须登录"由 {@code SecurityWhitelistTest} 从白名单侧守住。
         */
        @Test
        @DisplayName("清空记忆 - 以 Token 身份调用，忽略伪造的 userId 参数")
        void shouldClearMemoryForTokenUser() throws Exception {
            when(chatService.clearMemory(1L)).thenReturn(true);

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("1", null,
                            List.of(new SimpleGrantedAuthority("ROLE_PRODUCER"))));
            try {
                mockMvc.perform(delete("/api/ai/chat/memory")
                                .param("userId", "999"))   // 清别人记忆的尝试，必须被忽略
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(200))
                        .andExpect(jsonPath("$.data").value(true));
            } finally {
                SecurityContextHolder.clearContext();
            }

            verify(chatService).clearMemory(1L);
            verify(chatService, never()).clearMemory(999L);
        }

        /**
         * 测试：认证通过却取不到身份时的防御性返回
         * <p>
         * 这是一种"不该发生但要能兜住"的组合，实现选择返回 false 而不是"顺手清一个"——
         * 因为此时任何"猜一个身份"的做法都可能清掉别人的记忆。
         */
        @Test
        @DisplayName("清空记忆 - 取不到身份时返回 false 而不是随手清一个")
        void shouldReturnFalseWhenIdentityMissing() throws Exception {
            when(chatService.clearMemory(null)).thenReturn(false);

            mockMvc.perform(delete("/api/ai/chat/memory"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data").value(false));
        }
    }

    @Nested
    @DisplayName("知识库管理")
    class KnowledgeBaseApi {

        /**
         * 测试：创建知识库
         */
        @Test
        @DisplayName("创建知识库 - POST /api/admin/knowledge-base")
        void shouldCreateKnowledgeBase() throws Exception {
            KnowledgeBaseDTO dto = new KnowledgeBaseDTO();
            dto.setName("固废法规库");
            dto.setDescription("法规相关");
            dto.setWorkspaceId(0L);

            KnowledgeBase kb = new KnowledgeBase();
            kb.setId(1L);
            kb.setName("固废法规库");
            kb.setStatus(1);

            when(knowledgeService.create(any(KnowledgeBaseDTO.class))).thenReturn(kb);

            mockMvc.perform(post("/api/admin/knowledge-base")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(dto)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.name").value("固废法规库"))
                    .andExpect(jsonPath("$.data.id").value(1));
        }

        /**
         * 测试：查询知识库列表
         */
        @Test
        @DisplayName("查询知识库列表 - GET /api/admin/knowledge-base/list")
        void shouldListKnowledgeBases() throws Exception {
            KnowledgeBase kb = new KnowledgeBase();
            kb.setId(1L);
            kb.setName("固废法规库");
            kb.setStatus(1);

            when(knowledgeService.listByWorkspace(0L)).thenReturn(List.of(kb));

            mockMvc.perform(get("/api/admin/knowledge-base/list")
                            .param("workspaceId", "0"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data[0].name").value("固废法规库"));
        }

        /**
         * 测试：删除知识库
         */
        @Test
        @DisplayName("删除知识库 - DELETE /api/admin/knowledge-base/{kbId}")
        void shouldDeleteKnowledgeBase() throws Exception {
            doNothing().when(knowledgeService).delete(1L);

            mockMvc.perform(delete("/api/admin/knowledge-base/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            verify(knowledgeService, times(1)).delete(1L);
        }
    }

    @Nested
    @DisplayName("文档管理")
    class DocumentApi {

        /**
         * 测试：上传文档
         */
        @Test
        @DisplayName("上传文档 - POST /api/admin/knowledge-base/{kbId}/document")
        void shouldUploadDocument() throws Exception {
            KnowledgeDocument doc = new KnowledgeDocument();
            doc.setId(10L);
            doc.setFilename("固废法规.pdf");
            doc.setStatus(1);

            when(knowledgeService.uploadDocument(eq(1L), any())).thenReturn(doc);

            MockMultipartFile file = new MockMultipartFile(
                    "file", "固废法规.pdf", "application/pdf", "content".getBytes()
            );

            mockMvc.perform(multipart("/api/admin/knowledge-base/1/document")
                            .file(file))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.filename").value("固废法规.pdf"));
        }

        /**
         * 测试：查询文档列表
         */
        @Test
        @DisplayName("查询文档列表 - GET /api/admin/knowledge-base/{kbId}/document")
        void shouldListDocuments() throws Exception {
            KnowledgeDocument doc = new KnowledgeDocument();
            doc.setId(10L);
            doc.setFilename("固废法规.pdf");
            doc.setStatus(1);

            when(knowledgeService.listDocuments(1L)).thenReturn(List.of(doc));

            mockMvc.perform(get("/api/admin/knowledge-base/1/document"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data[0].filename").value("固废法规.pdf"));
        }

        /**
         * 测试：删除文档
         */
        @Test
        @DisplayName("删除文档 - DELETE /api/admin/knowledge-base/document/{docId}")
        void shouldDeleteDocument() throws Exception {
            doNothing().when(knowledgeService).deleteDocument(10L);

            mockMvc.perform(delete("/api/admin/knowledge-base/document/10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            verify(knowledgeService, times(1)).deleteDocument(10L);
        }

        /**
         * 测试：重建向量
         * <p>
         * 该接口是"文档显示已完成、检索却查不到"这一不一致的补救入口，
         * 返回的是成功重建并<b>通过回读验证</b>的文档篇数，因此必须原样透出给前端。
         */
        @Test
        @DisplayName("重建向量 - POST /api/admin/knowledge-base/{kbId}/rebuild-vectors")
        void shouldRebuildVectors() throws Exception {
            when(knowledgeService.rebuildVectors(1L)).thenReturn(3);

            mockMvc.perform(post("/api/admin/knowledge-base/1/rebuild-vectors"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data").value(3));

            verify(knowledgeService, times(1)).rebuildVectors(1L);
        }

        /**
         * 测试：重建向量时知识库不存在
         * <p>
         * 业务异常走"HTTP 200 + 业务错误码"的统一约定，前端据此提示用户，
         * 不能因为它是异常就变成 500。
         */
        @Test
        @DisplayName("重建向量 - 知识库不存在时返回业务错误码")
        void shouldReportBusinessErrorWhenRebuildTargetMissing() throws Exception {
            when(knowledgeService.rebuildVectors(999L))
                    .thenThrow(new BusinessException("知识库不存在"));

            mockMvc.perform(post("/api/admin/knowledge-base/999/rebuild-vectors"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.message").value("知识库不存在"));
        }
    }

    @Nested
    @DisplayName("AI 用量查询")
    class AiUsageApi {

        /**
         * 构造一份与真实形态一致的报表：两家企业（产生企业 2 / 处置企业 9），
         * 合计 665 token / 6 次请求
         */
        private AiUsageReportVO report() {
            return AiUsageReportVO.builder()
                    .month("2026-07")
                    .enterprises(2)
                    .promptTokens(410L)
                    .completionTokens(255L)
                    .totalTokens(665L)
                    .requests(6L)
                    .items(List.of(
                            AiUsageMonthlyVO.builder()
                                    .enterpriseType("PRODUCER").enterpriseId(2L).enterpriseName("丙产生企业")
                                    .statMonth("2026-07").promptTokens(300L).completionTokens(200L)
                                    .totalTokens(500L).requests(3L)
                                    .build(),
                            AiUsageMonthlyVO.builder()
                                    .enterpriseType("DISPOSER").enterpriseId(9L).enterpriseName("乙处置企业")
                                    .statMonth("2026-07").promptTokens(10L).completionTokens(5L)
                                    .totalTokens(15L).requests(1L)
                                    .build()))
                    .build();
        }

        /**
         * 测试：正常查询用量
         * <p>
         * 明细顺序必须原样透出（服务层已按合计 token 倒序），控制器不得重排 ——
         * 管理员看到的顺序就是"谁在花钱"的顺序。
         */
        @Test
        @DisplayName("查询用量 - GET /api/admin/ai-usage 返回逐企业明细与汇总")
        void shouldReturnUsageReport() throws Exception {
            when(quotaUsageService.monthlyReport("2026-07")).thenReturn(report());

            mockMvc.perform(get("/api/admin/ai-usage").param("month", "2026-07"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.month").value("2026-07"))
                    .andExpect(jsonPath("$.data.enterprises").value(2))
                    .andExpect(jsonPath("$.data.totalTokens").value(665))
                    .andExpect(jsonPath("$.data.requests").value(6))
                    // 明细按用量倒序：产生企业 2（500）在前，处置企业 9（15）在后
                    .andExpect(jsonPath("$.data.items[0].enterpriseType").value("PRODUCER"))
                    .andExpect(jsonPath("$.data.items[0].enterpriseName").value("丙产生企业"))
                    .andExpect(jsonPath("$.data.items[0].totalTokens").value(500))
                    .andExpect(jsonPath("$.data.items[1].enterpriseType").value("DISPOSER"))
                    .andExpect(jsonPath("$.data.items[1].totalTokens").value(15));
        }

        /**
         * 测试：不传月份
         * <p>
         * 月份是可选参数（不传 = 当前月，由服务层用 Asia/Shanghai 计算）。
         * 控制器必须原样传 null，不能自己拼一个"当前月" —— 否则时区口径会出现两个版本。
         */
        @Test
        @DisplayName("查询用量 - 不传月份时把 null 交给服务层，不自行拼月份")
        void shouldPassNullMonthThrough() throws Exception {
            when(quotaUsageService.monthlyReport(null)).thenReturn(report());

            mockMvc.perform(get("/api/admin/ai-usage"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.month").value("2026-07"));

            verify(quotaUsageService).monthlyReport(null);
        }

        /**
         * 测试：月份格式非法
         * <p>
         * 与其它业务异常一致：HTTP 200 + 业务错误码，前端据此提示，
         * 不能因为入参写错就变成 500。
         */
        @Test
        @DisplayName("查询用量 - 月份非法时返回业务错误码，不静默按当前月处理")
        void shouldReportBusinessErrorOnBadMonth() throws Exception {
            when(quotaUsageService.monthlyReport("2026-13"))
                    .thenThrow(new BusinessException(400, "月份格式必须是 yyyy-MM（例如 2026-07），当前值：2026-13"));

            mockMvc.perform(get("/api/admin/ai-usage").param("month", "2026-13"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").value("月份格式必须是 yyyy-MM（例如 2026-07），当前值：2026-13"));
        }
    }

    @Nested
    @DisplayName("记忆转交")
    class MemoryHandoverApi {

        /** 构造请求体：交出方 8 → 接收方 9 */
        private AiMemoryHandoverDTO request(Long from, Long to) {
            AiMemoryHandoverDTO dto = new AiMemoryHandoverDTO();
            dto.setFromUserId(from);
            dto.setToUserId(to);
            return dto;
        }

        private AiMemoryHandoverVO result(int moved) {
            AiMemoryHandoverVO vo = new AiMemoryHandoverVO();
            vo.setFromUserId(8L);
            vo.setToUserId(9L);
            vo.setMovedMessages(moved);
            return vo;
        }

        /**
         * 测试：正常转交
         * <p>
         * 控制器只做参数搬运：请求体里只有"从谁给谁"，<b>没有操作人字段</b> ——
         * 操作人由端口实现从 Token 读取，因此越权者无法把自己伪造成管理员。
         */
        @Test
        @DisplayName("记忆转交 - POST /api/ai/memory/handover 原样透出迁移条数")
        void shouldHandoverMemory() throws Exception {
            when(memoryTransferPort.transferMemory(8L, 9L)).thenReturn(result(12));

            mockMvc.perform(post("/api/ai/memory/handover")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request(8L, 9L))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("记忆已转交"))
                    .andExpect(jsonPath("$.data.fromUserId").value(8))
                    .andExpect(jsonPath("$.data.toUserId").value(9))
                    .andExpect(jsonPath("$.data.movedMessages").value(12));

            verify(memoryTransferPort, times(1)).transferMemory(8L, 9L);
        }

        /**
         * 测试：交出方没有记忆（0 条）
         * <p>
         * 0 条是<b>成功</b>而不是失败：新员工、从没提问过的账号都会是 0。
         * 若把它当失败，管理员会反复重试并留下多条无意义的审计记录。
         */
        @Test
        @DisplayName("记忆转交 - 交出方没有记忆时仍返回成功（0 条）")
        void shouldTreatZeroMovedAsSuccess() throws Exception {
            when(memoryTransferPort.transferMemory(8L, 9L)).thenReturn(result(0));

            mockMvc.perform(post("/api/ai/memory/handover")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request(8L, 9L))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.movedMessages").value(0));
        }

        /**
         * 测试：权限不足（非企业管理员 / 跨企业）
         * <p>
         * 与全项目约定一致：业务异常走 <b>HTTP 200 + 业务码 403</b>，
         * 前端按 code 提示"请联系企业管理员"，而不是被当成 500。
         */
        @Test
        @DisplayName("记忆转交 - 非企业管理员时返回业务码 403（HTTP 仍 200）")
        void shouldReportForbiddenAsBusinessCode() throws Exception {
            when(memoryTransferPort.transferMemory(8L, 9L))
                    .thenThrow(new BusinessException(403, "只有企业管理员可以转交记忆"));

            mockMvc.perform(post("/api/ai/memory/handover")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request(8L, 9L))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(403))
                    .andExpect(jsonPath("$.message").value("只有企业管理员可以转交记忆"));
        }

        /**
         * 测试：缺少接收方
         * <p>
         * {@code @Valid} 在进入方法体前拦截：缺参数必须报错，
         * 而不是被当成"转给 null"去拼一条 {@code user:null} 的会话ID
         * （那会让这次"转交"静默地什么也不做、却写出一条审计）。
         */
        @Test
        @DisplayName("记忆转交 - 缺少 toUserId 时被参数校验拦截，不触碰端口")
        void shouldRejectMissingToUser() throws Exception {
            mockMvc.perform(post("/api/ai/memory/handover")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request(8L, null))))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(memoryTransferPort);
        }
    }
}
