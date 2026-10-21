package com.solidwaste.ai.controller;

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
import com.solidwaste.ai.quota.AiUsageReportVO;
import com.solidwaste.common.RateLimitExceededException;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.common.util.RedisRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AI 功能 REST 控制器 —— 智能客服 + 知识库管理
 * <p>
 * 提供两类接口：
 * <ul>
 *   <li><b>公开接口</b>（/api/public/ai/chat）：无需登录即可使用 AI 智能客服对话</li>
 *   <li><b>管理接口</b>（/api/admin/knowledge-base/**）：需要管理员权限，管理知识库和文档</li>
 * </ul>
 * <p>
 * 使用 @RestController 注解表示所有方法返回值自动序列化为 JSON，
 * @RequiredArgsConstructor 通过 Lombok 生成构造器注入。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>两条完全不同的信任边界</b>：
 *       {@code /api/public/ai/chat} 由 {@code SecurityWhitelist} 放行，<b>匿名可访问</b>，
 *       因此它必须自己承担"防刷"责任（按 IP 限流，见 {@link #ANON_CHAT_LIMIT}）；
 *       而 {@code /api/admin/**} 由 Spring Security 的路径规则 + 方法级
 *       {@code @PreAuthorize("hasRole('ADMIN')")} <b>双重</b>保护。</li>
 *   <li><b>身份只信 Token</b>：公开接口允许匿名，但调用方<b>不能自带 userId</b> ——
 *       请求体 DTO 里根本没有该字段，身份一律由
 *       {@link #currentUserIdOrAnonymous()} 从 JWT 解析，取不到才退化为 0（匿名）。
 *       这样即便携带了伪造的 userId 也无处生效。</li>
 *   <li><b>限流在 Controller 层而不是 Service 层</b>：只有这个入口知道客户端 IP，
 *       而且限流属于接口防护而非业务规则；因此 ChatService 自身不做任何频控，
 *       任何绕过本控制器的调用都不会被限流。</li>
 *   <li><b>统一响应体</b>：所有方法都返回 {@code Result<T>}，
 *       业务失败通常以 HTTP 200 + 业务 code 表达；
 *       唯一的例外是限流，它抛 {@code RateLimitExceededException}，
 *       由全局异常处理器映射为 <b>HTTP 429</b>，便于前端按状态码退避重试。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：除记忆转交接口（{@link #handoverMemory} 用 {@code @Valid} 校验"双方用户ID非空"）外，
 * 本控制器<b>不做参数校验</b>，空问题、超大文件、不存在的 ID 都会被直接透传到 Service 层，
 * 参数层面的兜底需要在此处或 Service 层自行补足。
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AiController {

    /**
     * 匿名 AI 对话限流：单个 IP 在窗口内允许的最大请求数
     * <p>
     * 取值 20 是"够正常用户连续追问、又能挡住脚本刷量"的折中：
     * 每次对话都会真实调用付费的 LLM 与 Embedding 接口，阈值过高等于开放免费额度。
     * 注意阈值是<b>写死在代码里</b>的，调整需要重新编译，不能通过配置热改。
     */
    private static final int ANON_CHAT_LIMIT = 20;

    /**
     * 匿名 AI 对话限流窗口
     * <p>
     * 固定窗口语义：从<b>该 IP 的第一次请求</b>开始计时 1 分钟，计数到期自动清零。
     * 注意固定窗口存在临界突刺（窗口末尾与下一窗口开头可以连续通过约两倍配额），
     * 用于防刷足够，但不是严格匀速限流。
     */
    private static final Duration ANON_CHAT_WINDOW = Duration.ofMinutes(1);

    /**
     * 匿名 AI 对话限流 key 前缀
     * <p>
     * 最终 key 形如 {@code rate:ai:chat:1.2.3.4}，前缀用于与其他接口的限流计数隔离，
     * 避免不同业务共用同一计数器。修改前缀会使已有计数立即失效（等同于放行一轮）。
     */
    private static final String ANON_CHAT_KEY_PREFIX = "rate:ai:chat:";

    /**
     * 流式对话的 SSE 超时（毫秒）
     * <p>
     * 语义是"<b>整个流的生命期上限</b>"，不是"两次数据之间的间隔"：从客户端连上到流结束
     * 超过这个时间，容器会触发 {@code onTimeout}，此时必须<b>主动取消上游</b>
     * （见 {@link #chatStream}），否则模型还在生成、token 还在计费，而用户早就不在看了。
     * <p>
     * 取 120 秒是"够一次带工具调用的长回答、又不至于让僵尸连接长期占着容器线程"的折中。
     * 注意配置里没有对应的可调项：改它需要重新编译。
     */
    private static final long STREAM_TIMEOUT_MILLIS = 120_000L;

    /**
     * 流已经开始后才失败时，下发给前端的兜底提示
     * <p>
     * <b>刻意不带上异常信息</b>：这一帧会直接显示在用户气泡里，而模型地址、密钥片段、
     * 内部类名都可能出现在异常消息中。真正的失败原因只进服务端日志（见 {@link #chatStream}）。
     */
    private static final String STREAM_ERROR_MESSAGE = "AI 服务暂时不可用，请稍后再试";

    /**
     * AI 对话服务（构造器注入）
     * <p>
     * 接口类型，当前唯一实现是 {@code ChatServiceImpl}；本控制器只关心"问一句、答一句"。
     */
    private final ChatService chatService;
    /**
     * 知识库服务（构造器注入）
     * <p>
     * 承担知识库与文档的全部 CRUD；本控制器只做参数搬运与响应包装，不含业务逻辑。
     */
    private final KnowledgeService knowledgeService;
    /**
     * 基于 Redis 的固定窗口限流器（构造器注入）
     * <p>
     * 计数保存在 Redis 中，因此限流是<b>集群维度</b>的（多实例部署共享同一计数）；
     * 其内部实现了 fail-open —— Redis 故障时降级放行，不会因为限流组件不可用而拖垮对话接口。
     */
    private final RedisRateLimiter rateLimiter;

    /**
     * AI 用量查询服务（构造器注入）
     * <p>
     * <b>只读</b>：把 {@code t_ai_usage_monthly} 里的计量数据整理成管理端报表。
     * 企业名由 server 模块的 {@code AiEnterpriseDirectoryPort} 实现反查
     * （ai 模块看不到企业表），本类只负责暴露接口与鉴权。
     * <p>
     * 与 {@link KnowledgeService} 不同，本服务不产生任何写入 ——
     * 它不会调整额度、也不会修改计量数据，纯粹是"让配额看得见"。
     */
    private final AiQuotaUsageService quotaUsageService;

    /**
     * 记忆转交端口（构造器注入）
     * <p>
     * 「把离职员工的历史对话记忆交给同企业同事」是一件<b>跨模块</b>的事：要判定双方同属一家企业
     * （企业表）、确认操作人是该企业管理员（成员表），而 ai 模块看不到这两张表。
     * 因此这里只依赖端口，实现位于 server 模块的
     * {@code com.solidwaste.memory.AiMemoryTransferServiceImpl}
     * —— 与 {@code AiQuotaPort} / {@code AiEnterpriseDirectoryPort} 完全同构。
     * <p>
     * <b>本类不做任何权限判断</b>：接口上的 {@code @PreAuthorize} 只保证"是登录的企业用户"，
     * "必须是本企业管理员""双方必须同企业"这些真正关键的校验都在实现里做。
     * 换掉本控制器（例如将来加一个内部调用入口）不会绕过它们。
     */
    private final AiMemoryTransferPort memoryTransferPort;

    /**
     * 解析调用方用户ID —— 优先取 JWT 身份，匿名访问时返回 0
     * <p>
     * 本接口是公开接口（未登录也能用），因此不能强制登录；
     * 但只要携带了有效 Token，就必须使用 Token 中的身份，
     * <b>不能接受客户端传入的 userId</b>（否则可冒用他人会话历史）。
     * <p>
     * 注意：返回 0 只是"为了让非空列有位可放"的哨兵值，<b>不是真实用户ID</b>；
     * 所有匿名访客共用 0，下游无法据此区分不同访客（区分靠 sessionId）。
     *
     * @return 当前登录用户ID，匿名时返回 0
     *         <p>
     *         非 null：携带有效 Token 时返回 Token 中的用户ID（正整数），
     *         Token 缺失/无效/已过期时返回 {@code 0L}
     */
    private Long currentUserIdOrAnonymous() {
        Long userId = CurrentUserUtil.getUserIdOrNull();
        return userId == null ? 0L : userId;
    }

    /**
     * AI 智能客服对话（公开接口，无需登录）
     * <p>
     * 接收用户问题，调用 ChatService 执行 RAG 流程，返回 AI 生成的回答
     * 以及引用的知识库来源。如果前端未提供 sessionId，则自动生成 UUID。
     * <p>
     * <b>执行顺序（顺序不可调换）</b>：先限流，再补 sessionId，最后调用 LLM。
     * 限流必须放在最前面 —— 否则被限流的请求依然会产生一次 UUID 生成等无用开销，
     * 更重要的是要在真正花钱的调用之前把请求挡掉。
     * <p>
     * <b>注意（限流口径）</b>：限流维度是"客户端 IP"，不是用户也不是会话；
     * 同一个 IP 后的多个自然人共用 20 次/分钟的配额，
     * 而同一个用户换 IP（如切换网络）会获得新的配额。
     *
     * @param request     包含问题、会话ID、可选的知识库ID
     *                    <p>
     *                    不可为 null：请求体缺失或非法 JSON 时由 Spring MVC 在进入方法前返回
     *                    400，不会走到方法体内；但 {@code question} 为空不会被拦截，
     *                    会带着 null 继续调用模型。方法内部会<b>修改</b>该对象的 sessionId 字段。
     * @param httpRequest 原始 HTTP 请求
     *                    <p>
     *                    不可为 null（由 Spring MVC 注入），仅用于提取客户端 IP；
     *                    该参数<b>不参与</b>响应体构造，也不会被序列化。
     * @return 包含 AI 回答文本和引用来源的响应
     *         <p>
     *         统一包装为 {@code Result}；失败时不是返回 null，而是抛出异常
     *         （限流 → 429，模型/数据库异常 → 5xx 或业务错误码）
     * @throws RateLimitExceededException 该 IP 在 1 分钟窗口内超过 20 次请求时抛出，
     *         由全局异常处理器映射为 HTTP <b>429 Too Many Requests</b>；
     *         提示语刻意不包含阈值与剩余时间，避免被用来探测限流策略
     */
    @PostMapping("/public/ai/chat")
    public Result<ChatResponseVO> chat(@RequestBody ChatRequestDTO request, HttpServletRequest httpRequest) {
        // 匿名限流：本接口无需登录，但后端会真实调用付费 LLM API。
        // 若不限制，匿名脚本可无上限消耗 API 额度，而登录限流对此完全不起作用。
        String clientIp = resolveClientIp(httpRequest);
        // tryAcquire 返回剩余配额，>=0 表示放行；-1 是"已超限"的哨兵值（与"剩余 0 次"区分）
        if (rateLimiter.tryAcquire(ANON_CHAT_KEY_PREFIX + clientIp, ANON_CHAT_LIMIT, ANON_CHAT_WINDOW) < 0) {
            throw new RateLimitExceededException("请求过于频繁，请稍后再试");
        }

        // 如果没有会话ID，自动生成一个 UUID 作为新会话标识
        // 回填到请求对象上，这样落库与响应体里用的是同一个 sessionId，前端可保存后续接
        if (request.getSessionId() == null || request.getSessionId().isBlank()) {
            request.setSessionId(UUID.randomUUID().toString());
        }
        return Result.ok(chatService.chat(currentUserIdOrAnonymous(), request));
    }

    /**
     * AI 智能客服对话（<b>流式</b>，公开接口，无需登录） —— 边生成边下发，可被用户中途打断
     * <p>
     * <b>为什么需要它</b>：非流式的 {@link #chat} 必须等模型把整段回答生成完才能返回。
     * 用户一旦"输错了内容"，在长达十几秒的等待里既发不出新问题、也停不下这次生成 ——
     * 只能看着错误的问题烧掉企业的 token 配额。本接口把回答切成多帧实时下发，
     * 前端据此既能"边出字边看"，也能在点「停止」时让生成<b>真的停下</b>。
     * <p>
     * <b>打断是怎么生效的（链路必须完整，断一环就退化成"只是不显示了"）</b>：
     * <ol>
     *   <li>浏览器 {@code abort()} → 客户端关闭连接；</li>
     *   <li>容器发现连接不可写 → 本方法里的 {@code sendEvent} 返回 false → {@code dispose()}；</li>
     *   <li>取消信号沿 Reactor 链传到 WebClient → 到模型服务的 HTTP 连接关闭 → <b>模型停止生成</b>；</li>
     *   <li>{@code ChatService#stream} 的 {@code doFinally(CANCEL)} 收尾：
     *       按已产生的用量记账、把这次提问从记忆里撤销、不落库。</li>
     * </ol>
     * 第 4 步里的"记账"尤其容易被忽略：已生成的 token 是真实花掉的钱，
     * 不算就等于给"问一半就停"开了免费额度。
     * <p>
     * <b>⚠️ 响应体不是 {@code Result}</b>：成功时是 {@code text/event-stream}，
     * 每帧 {@code data} 是一个 JSON（见 {@link ChatStreamEvent}）。这是本项目唯一的例外，
     * 原因是流一旦开始就无法再改回 JSON 信封。
     * <p>
     * <b>但业务失败仍然遵守项目约定</b>：限流（429）、配额超限（200 + 业务码）都发生在
     * 创建 {@code SseEmitter} <b>之前</b>，因此前端拿到的仍是一个正常的 {@code Result} JSON ——
     * 前端就是靠"响应头不是 event-stream"来区分这两种情况的。这个顺序不能动：
     * 一旦先建 emitter 再检查，超配额的用户会收到一条空流，而不是一句可读的提示。
     * <p>
     * 注意：与非流式接口<b>共用同一个限流计数器</b>（同一个 IP 前缀），
     * 因此"流式刷一轮 + 非流式刷一轮"不会得到双倍配额。
     *
     * @param request     包含问题、会话ID、可选的知识库ID；缺 sessionId 时自动补 UUID
     * @param httpRequest 原始 HTTP 请求，仅用于取客户端 IP
     * @return SSE 发射器：由 Spring MVC 异步处理，本方法<b>立即</b>返回，
     *         之后的数据帧在订阅回调里逐步写出
     * @throws RateLimitExceededException 该 IP 超过限额时抛出（HTTP 429，此时尚未开启 SSE）
     * @throws com.solidwaste.common.BusinessException 配额超限时抛出（HTTP 200 + 业务码，尚未开启 SSE）
     */
    @PostMapping("/public/ai/chat/stream")
    public SseEmitter chatStream(@RequestBody ChatRequestDTO request, HttpServletRequest httpRequest) {
        // 限流与 sessionId 兜底：与非流式接口完全一致，且都必须发生在开启 SSE 之前
        String clientIp = resolveClientIp(httpRequest);
        if (rateLimiter.tryAcquire(ANON_CHAT_KEY_PREFIX + clientIp, ANON_CHAT_LIMIT, ANON_CHAT_WINDOW) < 0) {
            throw new RateLimitExceededException("请求过于频繁，请稍后再试");
        }
        if (request.getSessionId() == null || request.getSessionId().isBlank()) {
            request.setSessionId(UUID.randomUUID().toString());
        }

        // 配额等"会抛业务异常"的检查必须在这里同步做完 —— 一旦返回 SseEmitter，
        // 响应头就是 text/event-stream，再也无法返回 Result{code}（详见 ChatStreamPlan）
        ChatStreamPlan plan = chatService.prepareStream(currentUserIdOrAnonymous(), request);

        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MILLIS);
        AtomicReference<Disposable> subscription = new AtomicReference<>();

        // publishOn(boundedElastic)：增量到达时线程来自 Netty 事件循环，而 emitter.send 是
        // 同步写 Servlet 输出流 —— 客户端一慢就会阻塞，绝不能占着事件循环线程
        subscription.set(chatService.stream(plan)
                .publishOn(Schedulers.boundedElastic())
                .subscribe(
                        event -> {
                            if (!sendEvent(emitter, event)) {
                                // 连接已断：立即取消上游，而不是继续把剩下的回答生成完
                                disposeQuietly(subscription);
                            }
                        },
                        error -> {
                            // 详细原因只进日志：这一帧会被直接显示在用户气泡里
                            log.warn("流式对话中途失败: sessionId={}", plan.sessionId(), error);
                            sendEvent(emitter, ChatStreamEvent.error(STREAM_ERROR_MESSAGE));
                            emitter.complete();
                        },
                        emitter::complete));

        // 连接结束（正常完成 / 客户端断开）后释放订阅：客户端断开时这一步就是"停止生成"的起点
        emitter.onCompletion(() -> disposeQuietly(subscription));
        emitter.onTimeout(() -> {
            // 超时同样必须取消上游，否则模型会继续算完、继续计费，而用户早已不在看
            disposeQuietly(subscription);
            emitter.complete();
        });
        emitter.onError(error -> disposeQuietly(subscription));
        return emitter;
    }

    /**
     * 向 SSE 连接写一帧
     * <p>
     * <b>为什么把异常吞掉而不是往外抛</b>：客户端断开（关页面、点停止、切网络）是<b>正常业务事件</b>，
     * 不是故障。若让它冒泡，只会在日志里制造一堆"流式对话中途失败"的假告警，
     * 掩盖真正的模型错误。返回 false 让调用方据此取消订阅，才是正确处置。
     *
     * @param emitter 目标连接
     * @param event   要下发的一帧
     * @return {@code true} 写入成功；{@code false} 表示连接已不可写（调用方应 dispose）
     */
    private boolean sendEvent(SseEmitter emitter, ChatStreamEvent event) {
        try {
            // 显式指定 JSON 类型：帧内容是对象，交给 Jackson 序列化，
            // 且字符串里的换行会被转义成 \n，不会把一帧拆成多行破坏 SSE 格式
            emitter.send(SseEmitter.event().data(event, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            // IOException：连接已断；IllegalStateException：emitter 已完成（超时/已完成后再写）
            return false;
        }
    }

    /**
     * 取消上游订阅（幂等、线程安全）
     * <p>
     * 会并发调用：{@code onCompletion}/{@code onTimeout}/{@code onError} 与"写帧失败"都可能触发，
     * 而 {@code subscription} 在极早断开时还可能仍是 null。
     *
     * @param subscription 持有订阅的引用；可为空
     */
    private void disposeQuietly(AtomicReference<Disposable> subscription) {
        Disposable disposable = subscription.get();
        if (disposable != null && !disposable.isDisposed()) {
            disposable.dispose();
        }
    }

    /**
     * 清空当前登录用户的对话记忆（需登录，任何角色可用）
     * <p>
     * <b>本接口不在免认证白名单里</b>：路径不属于 {@code SecurityWhitelist.PUBLIC_PATHS}
     * （那份白名单只放行 {@code /api/public/**} 与 {@code /api/auth/**} 等），
     * 因此未携带有效 Token 的请求会由 Spring Security 直接返回 401，根本走不到方法体。
     * 方法上的 {@code @PreAuthorize("isAuthenticated()")} 是第二道保险 ——
     * 万一将来有人误把本路径加进白名单，这里仍会拦住匿名请求。
     * <p>
     * <b>身份只来自 Token</b>：不接收任何用户ID参数（理由同 {@link #chat}），
     * 否则任何人都能清掉指定用户的记忆。
     *
     * @return 是否真的执行了清空
     *         <p>
     *         {@code true} 表示已清空（原本就没有记忆时同样返回 true，属幂等）；
     *         {@code false} 只会出现在"认证通过却取不到用户ID"这种不应存在的组合下，
     *         属于防御性返回，不是业务失败
     */
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/ai/chat/memory")
    public Result<Boolean> clearChatMemory() {
        // 认证明明已经通过却取不到 userId，说明认证链路与身份读取不一致；
        // 此时绝不能"顺手清一个"，宁可返回 false 让调用方看到没生效
        Long userId = CurrentUserUtil.getUserIdOrNull();
        return Result.ok(chatService.clearMemory(userId));
    }

    /**
     * 把某位同事的历史对话记忆转交给同企业的另一位同事（企业管理员）
     * <p>
     * <b>为什么需要它</b>：记忆按人私有（会话ID = {@code user:<userId>}），
     * 员工离职后交接工作时，接手的人面对的是一段"没有前情"的新对话 ——
     * 之前积累的上下文（问过什么、当时的结论）全部丢失。
     * 转交是把这个上下文整体改挂到接手人名下，而不是复制（交出方不再拥有）。
     * <p>
     * <b>为什么不是"共享给同事"</b>：共享意味着两个人的提问会写进同一条记忆，
     * 且彼此能看到对方的问题。产品决策是同企业内<b>显式转交</b>：
     * 一次操作、有审计、归属唯一。
     *
     * <b>关键设计与约定</b>
     * <ul>
     *   <li><b>权限在 Service 层，不在注解里</b>：{@code @PreAuthorize} 只能表达"是企业用户"，
     *       "必须是该企业管理员 + 双方必须同企业"需要查库，因此由
     *       {@link AiMemoryTransferPort} 的实现判断并抛 403。
     *       只有如此，将来新增其它调用入口（定时任务、内部接口）才不会绕过校验。</li>
     *   <li><b>操作人身份来自 Token</b>：请求体只有"给谁、从谁"，没有操作人；
     *       越权者无法把自己伪造成管理员。</li>
     *   <li><b>匿名不可用</b>：与 {@code /public/ai/chat} 不同，本接口要求登录且属于企业
     *       —— 记忆内容是当事人的对话记录，不允许匿名路径触碰。</li>
     *   <li><b>movedMessages = 0 是成功</b>：交出方本来就没有记忆（新员工、从没提问）时同样返回成功，
     *       前端应提示"该账号没有历史记忆"，而不是让管理员反复重试。</li>
     * </ul>
     *
     * @param dto 交出方与接收方的用户ID（{@code @Valid} 保证两者非空；"不能转给自己""必须同企业"
     *            在实现里判断，因为它们需要查询数据库才能给出有意义的错误提示）
     * @return 转交结果：双方用户ID + 实际迁移的消息条数
     */
    @PreAuthorize("hasAnyRole('PRODUCER','DISPOSER')")
    @PostMapping("/ai/memory/handover")
    public Result<AiMemoryHandoverVO> handoverMemory(@Valid @RequestBody AiMemoryHandoverDTO dto) {
        AiMemoryHandoverVO vo = memoryTransferPort.transferMemory(dto.getFromUserId(), dto.getToUserId());
        return Result.ok("记忆已转交", vo);
    }

    /**
     * 解析客户端真实 IP —— 作为匿名限流的维度
     * <p>
     * <b>前提与风险</b>：优先取 {@code X-Forwarded-For} 的第一段，这要求应用部署在
     * <b>可信反向代理之后</b>，并由代理负责剥离客户端自带的同名请求头。
     * 若应用直接对外暴露且网关未做处理，攻击者可伪造该头来绕过限流；
     * 直连场景下该头通常不存在，方法会自动回退到 {@code getRemoteAddr()}。
     * <p>
     * <b>注意</b>：本方法只做"取值"，不判断代理是否可信，也不校验 IP 格式 ——
     * 伪造出的任意字符串都会被当作限流 key 使用（因此无法通过该校验获得任何好处，
     * 但可以无限更换 key 来绕过限流，这正是上面强调"必须在可信代理之后"的原因）。
     *
     * @param request HTTP 请求
     *                <p>
     *                不可为 null，由 Spring MVC 注入。
     * @return 客户端 IP
     *         <p>
     *         恒为非 null：依次尝试 {@code X-Forwarded-For} 首段、{@code X-Real-IP}、
     *         {@code getRemoteAddr()}；前两者为空或全空白时才会回退，
     *         直连场景下最终返回的一定是 TCP 对端地址（不会被伪造）。
     */
    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            // XFF 形如 "client, proxy1, proxy2"，只有第一段是原始客户端
            // 取首段是为了在多层代理下仍按真实客户端限流；若代理未剥离伪造头则会失真
            String first = forwarded.split(",")[0].trim();
            if (StringUtils.hasText(first)) {
                return first;
            }
        }
        // 部分网关只设置 X-Real-IP 而不设置 XFF，这里作为第二优先级兜底
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        // 最终兜底：TCP 对端地址，直连或代理未附加任何头时使用，无法被客户端伪造
        return request.getRemoteAddr();
    }

    /**
     * 创建知识库（管理员接口）
     * <p>
     * 只创建元数据记录，不涉及向量库；新知识库需要再上传文档才可被检索。
     * <p>
     * 注意：{@code @PreAuthorize} 与方法内的业务校验是两回事，
     * 本方法<b>不校验 dto 内容</b>，名称为空同样会创建成功。
     *
     * @param dto 知识库名称、描述、工作空间ID
     *            <p>
     *            不可为 null；{@code workspaceId} 为 null 时按平台级(0)处理，
     *            {@code name} 语义必填但无代码校验。
     * @return 创建成功的知识库实体
     *         <p>
     *         含回填的主键、状态(1) 与审计时间字段，前端可直接用其中的 id 继续上传文档
     * @throws org.springframework.security.access.AccessDeniedException
     *         当前登录用户不具备 ADMIN 角色时抛出（在进入方法体之前就被拦截）
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/knowledge-base")
    public Result<KnowledgeBase> createKnowledgeBase(@RequestBody KnowledgeBaseDTO dto) {
        return Result.ok(knowledgeService.create(dto));
    }

    /**
     * 查询知识库列表（管理员接口）
     * <p>
     * 只返回启用状态的知识库，已停用与已删除的不会出现。
     *
     * @param workspaceId 工作空间ID，0 表示查询平台级知识库
     *                    <p>
     *                    可选参数：请求未带时由 {@code defaultValue} 兜底为 {@code 0}，
     *                    因此<b>不会为 null</b>；取值范围为 {@code 0} 或正整数。
     *                    传负数或不存在的空间ID只会得到空列表，不会报错。
     * @return 知识库列表（按创建时间倒序）
     *         <p>
     *         无数据时为空列表；<b>未分页</b>，数据量大时需前端自行控制展示
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/knowledge-base/list")
    public Result<List<KnowledgeBase>> listKnowledgeBase(
            @RequestParam(required = false, defaultValue = "0") Long workspaceId) {
        return Result.ok(knowledgeService.listByWorkspace(workspaceId));
    }

    /**
     * 删除知识库（管理员接口）
     * <p>
     * 同时删除知识库关联的所有文档记录和向量数据。
     * <p>
     * 注意：这是<b>不可逆</b>操作 —— 向量数据被物理删除且无法随事务回滚恢复，
     * 而数据库侧只是逻辑删除，二者不一致，因此不要在界面上提供"撤销删除"的错觉。
     * <p>
     * 注意：知识库不存在时同样返回成功（Service 不做存在性校验），
     * 前端无法据此判断是否真的删掉了东西。
     *
     * @param kbId 知识库ID
     *             <p>
     *             来自 URL 路径变量，由 Spring MVC 转换为 {@code Long}；
     *             非数字路径会在进入方法前返回 400；逻辑上应为正整数。
     * @return 操作结果
     *         <p>
     *         固定返回成功提示"知识库已删除"，数据部分为 {@code null}（{@code Result<Void>}）
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     */
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/knowledge-base/{kbId}")
    public Result<Void> deleteKnowledgeBase(@PathVariable Long kbId) {
        knowledgeService.delete(kbId);
        return Result.ok("知识库已删除", null);
    }

    /**
     * 上传文档到知识库（管理员接口）
     * <p>
     * 支持 PDF/Word/TXT 等格式，上传后自动完成解析、分段、向量化、存储。
     * <p>
     * 注意：这是<b>同步</b>接口，处理耗时可观（Tika 解析 + 多次 Embedding 调用 +
     * 1 次回读验证），大文件容易触发网关/前端超时；接口没有进度查询，
     * 超时并不代表服务端已停止处理。
     * <p>
     * 注意：服务端会校验扩展名白名单（pdf/doc/docx/txt）与非空文件；
     * 大小上限由 {@code spring.servlet.multipart.max-file-size}（20MB）在进入控制器前拦截，
     * 超限返回 <b>413</b> 并附带真实上限。重复上传同一文件仍会产生重复向量
     * （此时可删除多出来的文档记录）。
     *
     * @param kbId 目标知识库ID
     *             <p>
     *             来自 URL 路径变量，应为正整数且必须已存在，否则抛业务异常
     * @param file 上传的文件（MultipartFile）
     *             <p>
     *             表单字段名固定为 {@code file}；缺失时 Spring MVC 在进入方法前返回 400。
     *             文件内容由 Tika 嗅探，但服务层会先按<b>扩展名</b>做白名单校验。
     * @return 文档实体（包含处理状态）
     *         <p>
     *         成功时为状态 1（已完成，且向量已通过回读验证）的文档，含分段数；
     *         失败时不返回该对象而是抛异常，且失败原因（2 解析失败 / 3 向量未生效）
     *         会持久化在文档列表中，便于管理员据此决定"重新上传"还是"重建向量"
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     * @throws com.solidwaste.common.BusinessException 知识库不存在、文件为空、
     *         扩展名不受支持、解析失败或向量未生效时抛出
     *         <p>
     *         对应 HTTP 200 + 业务错误码；文件超过 multipart 上限则由全局异常处理器返回 413
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/knowledge-base/{kbId}/document")
    public Result<KnowledgeDocument> uploadDocument(@PathVariable Long kbId,
                                                     @RequestParam("file") MultipartFile file) {
        return Result.ok(knowledgeService.uploadDocument(kbId, file));
    }

    /**
     * 重建知识库下全部文档的向量（管理员接口）
     * <p>
     * 用于修复「MySQL 里文档显示已完成、但检索不到内容」的不一致
     * （向量库重启丢数据、索引被重建、写入时索引未生效等）。
     * 实现按文档重放"分段 → 写向量 → 回读验证"，<b>不需要重新上传文件</b>，
     * 因为解析后的全文已存在文档记录的 {@code content} 字段中。
     * <p>
     * <b>这是一个会产生真实费用的接口</b>：每篇文档都会重新调用 Embedding
     * （分段数 + 1 次/篇）。逐篇失败不会中断整体，失败文档的状态记为 3，
     * 因此返回值与文档列表里的状态共同构成执行报告。
     * <p>
     * 注意：本接口<b>同步执行</b>且耗时与文档量成正比，文档较多时前端可能超时；
     * 超时并不代表服务端已停止，可稍后刷新文档列表查看状态变化。
     *
     * @param kbId 知识库ID
     *             <p>
     *             来自 URL 路径变量，应为正整数且必须已存在，否则抛业务异常
     * @return 成功重建并通过回读验证的文档篇数
     *         <p>
     *         返回 0 表示没有可重建的文档（知识库为空或文档未留存全文），
     *         <b>不是执行失败</b>；知识库不存在时抛业务异常而不是返回 0
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     * @throws com.solidwaste.common.BusinessException 知识库不存在时抛出
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/knowledge-base/{kbId}/rebuild-vectors")
    public Result<Integer> rebuildVectors(@PathVariable Long kbId) {
        int rebuilt = knowledgeService.rebuildVectors(kbId);
        return Result.ok("向量重建完成，成功 " + rebuilt + " 篇文档", rebuilt);
    }

    /**
     * 查询知识库下的文档列表（管理员接口）
     * <p>
     * 返回该知识库下全部状态的文档，且<b>包含解析后的全文</b>，
     * 文档较多时响应体可能很大，不建议高频调用。
     *
     * @param kbId 知识库ID
     *             <p>
     *             来自 URL 路径变量，逻辑上应为正整数；不校验是否存在，
     *             传入不存在的 ID 返回空列表
     * @return 文档列表（按创建时间倒序）
     *         <p>
     *         无数据时为空列表；未分页
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/knowledge-base/{kbId}/document")
    public Result<List<KnowledgeDocument>> listDocuments(@PathVariable Long kbId) {
        return Result.ok(knowledgeService.listDocuments(kbId));
    }

    /**
     * 删除文档（管理员接口）
     * <p>
     * 同时删除向量库中该文档的所有向量数据。
     * <p>
     * 注意：Service 层此方法<b>没有事务</b>，向量删除与数据库删除之间存在不一致窗口；
     * 且文档不存在时也返回成功，前端不能以"接口成功"推断文档确实被删除了。
     *
     * @param docId 文档ID
     *              <p>
     *              来自 URL 路径变量，逻辑上应为正整数；非数字路径在进入方法前返回 400
     * @return 操作结果
     *         <p>
     *         固定返回成功提示"文档已删除"，数据部分为 {@code null}
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     */
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/knowledge-base/document/{docId}")
    public Result<Void> deleteDocument(@PathVariable Long docId) {
        knowledgeService.deleteDocument(docId);
        return Result.ok("文档已删除", null);
    }

    /**
     * 查询某个月的企业 AI 用量（管理员接口）
     * <p>
     * 背景：配额一旦生效就成了"看不见的开关" —— 企业被拦下来时，管理员既不知道
     * 是哪家用掉的，也无法判断限额该调高还是调低。本接口补上这个可观测性缺口。
     *
     * <b>行为要点</b>
     * <ul>
     *   <li><b>只读</b>：不改计量数据、不改额度（额度目前只能改
     *       {@code ai.quota.monthly-tokens} 并重启）。</li>
     *   <li><b>按企业统计，不按账号</b>：同一家企业下的多个员工会合并成一行 ——
     *       这正是"多开账号不能绕过配额"的体现。</li>
     *   <li><b>月份不传 = 当前月</b>（Asia/Shanghai）；传了但格式非法（如 {@code 2026-1}、
     *       {@code 2026-13}）会抛业务异常，<b>不会</b>静默按当前月返回
     *       —— 否则调用方会拿到一份"看起来正常"的错误数据。</li>
     *   <li><b>该月无用量不是 404</b>：返回空明细 + 全 0 汇总，
     *       让前端不必把"没有数据"当成异常分支处理。</li>
     * </ul>
     *
     * @param month 统计月份，格式 {@code yyyy-MM}；不传则查询当前月
     * @return 该月用量报表：逐企业明细（按合计 token 倒序）+ 汇总
     *         <p>
     *         响应体 {@code code=200} 且 {@code data.month} 是真正生效的月份 ——
     *         前端应以它为准，而不是以自己请求时填的值为准
     * @throws org.springframework.security.access.AccessDeniedException 非 ADMIN 角色时抛出
     *         <p>
     *         注意：与其它管理接口一致，越权由 Spring Security 方法级注解拦截，
     *         抛出后由全局处理器转成响应体（HTTP 状态取决于该处理器的既有约定）
     * @throws com.solidwaste.common.BusinessException 月份格式非法时抛出（code=400）
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/ai-usage")
    public Result<AiUsageReportVO> monthlyAiUsage(@RequestParam(required = false) String month) {
        return Result.ok(quotaUsageService.monthlyReport(month));
    }
}
