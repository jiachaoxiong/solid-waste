package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.chat.ChatService;
import com.solidwaste.ai.chat.ChatStreamEvent;
import com.solidwaste.ai.chat.ChatStreamPlan;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.entity.AiConversation;
import com.solidwaste.ai.mapper.AiConversationMapper;
import com.solidwaste.ai.memory.AiMemoryKeys;
import com.solidwaste.ai.memory.MybatisChatMemoryRepository;
import com.solidwaste.ai.quota.AiEnterpriseRef;
import com.solidwaste.ai.quota.AiQuotaPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * AI 智能客服实现 —— 基于 Spring AI ChatClient + QuestionAnswerAdvisor（RAG 管道）
 * <p>
 * 核心流程（RAG 检索增强生成）：
 * <ol>
 *   <li><b>问题向量化</b>：将用户问题通过通义千问 Embedding 模型转为向量</li>
 *   <li><b>知识库检索 Top-K</b>：在 Redis VectorStore 中检索最相似的文档片段
 *       （条数由 {@code rag.top-k} 决定，默认 3；低于 {@code rag.similarity-threshold}
 *       的片段会被直接丢弃，因此"检索结果为空"是正常业务结果而非故障）</li>
 *   <li><b>上下文增强</b>：将检索到的文档片段作为上下文注入 system prompt</li>
 *   <li><b>LLM 生成</b>：DeepSeek Chat 模型基于增强后的上下文生成专业回答</li>
 * </ol>
 * <p>
 * 使用 @Service 注解将其注册为 Spring Bean，通过 @RequiredArgsConstructor 实现构造器注入。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态、可并发</b>：本类不持有任何可变实例字段，依赖都是单例 Bean，
 *       因此可以被多个请求线程同时调用。多轮上下文不放在本类里，而是由注入的
 *       {@link ChatMemory} 按会话ID保存，本类只负责决定"挂不挂、用哪个会话ID"以及清除。</li>
 *   <li><b>多轮记忆：只有登录用户有，且按 userId 隔离</b>：{@code userId > 0} 时按请求挂上
 *       {@link MessageChatMemoryAdvisor}，会话ID由服务端拼成 {@code user:<userId>}；
 *       匿名（{@code userId = 0}）<b>不挂</b>记忆 advisor，每一轮都是独立的一次 RAG。
 *       <b>刻意不用前端传来的 {@code sessionId} 当记忆键</b> —— 该值由前端生成并写在请求体里，
 *       任何人拿到同一个值就能读到那段历史；{@code sessionId} 只用于落库分组。
 *       代价是同一用户的所有会话共享同一条记忆，因此"新建会话"必须调用
 *       {@link #clearMemory(Long)} 才真的忘记（这也是该方法存在的唯一理由）。
 *       记忆是内存实现，<b>进程重启即全部丢失</b>。</li>
 *   <li><b>检索范围由向量元数据决定</b>：{@code kb_id} 能作为过滤条件，
 *       是因为它已在 {@code AiConfig#vectorStore} 中注册为 numeric 元数据字段；
 *       引用来源能显示出文件名，也是因为 {@code filename} 被注册为 tag 字段。
 *       <b>改动向量元数据的注册处必须同步检查本类</b>。</li>
 *   <li><b>不在事务中</b>：RAG 主流程包含外部付费 API 调用，无法也不应纳入数据库事务；
 *       落库失败不会回滚已生成的回答（回答照样返回给用户，只是没有留痕）。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：本类每次调用都会产生<b>真实费用</b>（一次 Embedding + 一次对话生成），
 * 因此调用方必须限流（由 {@code AiController} 按 IP 承担），本类自身不做任何频控。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    /**
     * ChatClient 由 AiConfig 预配置，已包含 QuestionAnswerAdvisor 默认 advisor
     * <p>
     * 通过 Lombok {@code @RequiredArgsConstructor} 生成的构造器注入（唯一的构造器，
     * Spring 4.3+ 无需再加 {@code @Autowired}）。因为默认 advisor 已经绑定，
     * 本类调用时<b>不需要、也不应该</b>再手工去操作 VectorStore ——
     * 检索由 advisor 在 {@code call()} 内部完成。
     */
    private final ChatClient chatClient;
    /**
     * 对话模型 —— 本类只用它<b>读取当前实际配置的模型名</b>，不直接发起调用
     * <p>
     * 存在的唯一理由是消除"落库模型名"与"真实模型"之间的漂移：
     * 该名称此前是硬编码字符串，改 {@code spring.ai.openai.chat.options.model} 不会同步，
     * 于是 {@code t_ai_conversation.model} 长期记着旧模型名（实测 45 条记录全部失真）。
     * 现在改为向模型自身查询，配置即事实来源。
     * <p>
     * 注意：这里注入的是 {@code ChatModel}（对话模型 Bean），与 {@code ChatClient} 的区别是
     * ChatClient 是"带 advisor 的调用门面"，而 ChatModel 持有选项（含模型名）。
     */
    private final ChatModel chatModel;
    /**
     * AI 对话记录的 MyBatis-Plus Mapper
     * <p>
     * 同样由构造器注入。落库失败会抛出运行时异常并中断本次对话的返回，
     * 但此时 LLM 已经生成完毕（费用已产生），属于「花了钱但没留痕」的窗口。
     */
    private final AiConversationMapper conversationMapper;
    /**
     * Jackson 序列化工具，用于将引用来源转为 JSON 存储
     * <p>
     * 由 Spring Boot 自动配置提供的单例 {@code ObjectMapper} 注入。
     * 注意它的全局配置（如时间格式、未知字段策略）会同时影响 Web 层的 JSON 输出，
     * 因此不要为了本类的序列化需求去改全局 ObjectMapper 配置。
     */
    private final ObjectMapper objectMapper;
    /**
     * 对话记忆存储（进程内）—— 只用于 {@link #clearMemory(Long)}，"读写"由 advisor 负责
     * <p>
     * 与 {@link #chatMemoryAdvisor} 是<b>同一个 Bean</b>：advisor 由 {@code AiConfig#chatMemoryAdvisor}
     * 用这个 {@code ChatMemory} 构造（容器里只有一个 {@code ChatMemory}），
     * 因此"清掉的"与"对话时读写的"必然是同一份存储 —— 改动 {@code AiConfig} 时需保持该关系。
     */
    private final ChatMemory chatMemory;
    /**
     * 对话记忆 advisor —— 只对<b>登录用户</b>按请求挂载（见类注释）
     * <p>
     * 由 {@code AiConfig} 注册成 Bean 而不是放进 ChatClient 的默认 advisor：
     * 它要求每次调用都带 {@code ChatMemory.CONVERSATION_ID} 参数，否则直接抛断言异常，
     * 而匿名请求没有可信身份可作会话ID。
     */
    private final MessageChatMemoryAdvisor chatMemoryAdvisor;
    /**
     * 企业配额端口 —— 回答"这次对话算在哪家企业头上、还能不能用"
     * <p>
     * 接口在 ai 模块、实现在 server 模块（{@code com.solidwaste.quota.AiQuotaServiceImpl}）：
     * 解析企业归属必须查 {@code t_producer_enterprise} / {@code t_disposer_enterprise}，
     * 而 ai 模块的依赖只有 common，看不到企业表 —— 因此这里只依赖抽象，
     * 与 {@code AiTool}（接口在 ai、实现在 server）是同一套依赖倒置。
     * <p>
     * <b>调用顺序不可颠倒</b>：{@code resolve} → {@code assertWithinQuota}（都在付费调用之前）→
     * {@code recordUsage}（拿到响应之后）。漏掉中间那一步，配额就形同虚设。
     */
    private final AiQuotaPort quotaPort;

    /**
     * 记忆仓储 —— 唯一用途是「用户中止回答时，把那条提问从记忆里撤销」
     * <p>
     * <b>为什么要绕开 {@link ChatMemory} 直接依赖仓储</b>：{@code ChatMemory} 只有
     * {@code add/get/clear} 三个方法，<b>没有任何"删一条"的能力</b>；而中止场景恰恰需要
     * "精确删掉最后那条 user 消息"。框架的记忆窗口
     * （{@code MessageWindowChatMemory}）本身是无缓存、每次读写都走仓储的，
     * 因此这里直接对仓储做一次定向删除，下一轮 {@code get()} 立刻就能看到结果 ——
     * 见 {@code MessageWindowChatMemory#get} 只有一行
     * {@code return this.chatMemoryRepository.findByConversationId(conversationId)}。
     * <p>
     * <b>⚠️ 这个结论依赖"记忆无本地缓存"</b>：若将来把记忆实现换成带缓存的版本
     * （例如为了性能在进程内缓存最近 N 条），本类的撤销会变成"删了库、缓存里还在"，
     * 表现为"用户明明中止了，AI 下一轮却还在回答那个错问题"。届时必须改成经由抽象删除。
     * <p>
     * 注入的是具体类型而不是接口：项目里只有一个记忆实现，且这里需要的正是它的
     * 扩展方法（{@code ChatMemoryRepository} 接口里没有）。
     */
    private final MybatisChatMemoryRepository memoryRepository;

    /**
     * 无法确定模型名时的落库占位值
     * <p>
     * 刻意不用"某个具体模型名"兜底：那样会把"读不到配置"伪装成"用的是这个模型"，
     * 与本次修复要消除的失真问题同类。{@code unknown} 是一个一眼能看出"没取到"的值。
     */
    private static final String UNKNOWN_MODEL = "unknown";

    /**
     * 记忆会话ID前缀 —— 最终形态为 {@code user:<userId>}
     * <p>
     * 前缀的意义不只是可读性：它让"记忆键"与"前端传来的 sessionId"在形态上就不可能相同，
     * 避免日后有人图省事直接把 sessionId 传进来当记忆键（那会让任何人凭一个字符串读到别人的历史）。
     * <p>
     * 注意键里<b>只有 userId</b>，不含 sessionId：条目数因此天然有界（最多等于平台用户数），
     * 不会因为前端每次刷新都换 sessionId 而在内存里无限堆积。
     */
    // 前缀的唯一定义在 AiMemoryKeys：记忆转交（server 模块的 AiMemoryTransferServiceImpl）
    // 必须按同一规则改写会话ID，这里只做别名，避免两处各拼一遍 "user:" —— 那种重复一旦漂移，
    // 转交会"成功"地一条都搬不走，且不报任何错
    private static final String MEMORY_CONVERSATION_ID_PREFIX = AiMemoryKeys.USER_PREFIX;

    /**
     * 固废管理领域专用系统提示词（注入到每次 LLM 调用的 system message 中）
     * <p>
     * 用 Java 文本块书写，保留换行与缩进，便于直接对照修改。
     * 它的作用是<b>限定回答领域与语气</b>，并显式要求"优先引用知识库内容、超出范围要如实告知"，
     * 这是抑制模型幻觉的主要手段（属于提示词层面的软约束，不是硬校验）。
     * <p>
     * 同时明确要求：<b>检索为空或检索内容与问题无关时，必须先声明"知识库中没有找到相关内容"</b>，
     * 再基于通用知识回答并注明未经佐证。这条约束是配合 {@code rag.similarity-threshold}
     * （检索加了下限后必然出现空结果）而加的 —— 没有它，模型会在空上下文下凭训练记忆作答，
     * 而用户看到"没有引用来源"也未必意识到答案缺乏依据。
     * <p>
     * 注意：该常量与 {@code AiConfig#chatClient} 中的 {@code QuestionAnswerAdvisor} 是两个独立的
     * 提示词来源 —— advisor 会把检索到的片段拼进<b>用户消息</b>，而本提示词是<b>系统消息</b>，
     * 两者叠加后才会送给模型。因此调整回答风格改这里，调整检索行为要改 advisor。
     */
    private static final String SYSTEM_PROMPT = """
            你是京津冀固废综合管理平台的 AI 智能助手，专门解答固体废物管理相关问题。
            你的知识范围包括：
            - 固废分类标准（工业固废、建筑垃圾、生活垃圾、危险废物）
            - 固废处理方式（回收、填埋、焚烧、资源化利用）
            - 固废相关政策法规（京津冀地区）
            - 平台使用帮助（固废发布、处置交易、运输路线等）

            回答要求：
            1. 若上下文中提供了知识库内容且与问题相关，优先依据它回答，不要与之矛盾。
            2. 若没有提供知识库内容，或提供的内容与问题无关，请先明确说明
               "平台知识库中没有找到相关内容"，再基于通用知识简要回答，
               并注明这部分内容未经平台知识库佐证。
            3. 绝对不要编造知识库中不存在的条款、标准编号、文件名称或统计数据。
            4. 若问题超出固废管理与本平台范围，请如实告知用户。
            5. 使用简洁、专业的语言，不要输出 HTML、脚本或 Markdown 代码块。
            6. 涉及本平台自身经营数据的问题（企业数量、固废发布量、处置量、订单趋势、
               城市分布、分类占比、完成率等）必须调用工具查询后回答，
               不要凭知识库内容或自身记忆估算、编造数字；
               若工具返回空数据，就如实说明"平台当前没有相关数据"。
               工具返回的数字可以直接引用，但不要自行推算出工具没有给出的指标。

            说明：第 2、3 条是针对"检索为空仍强行作答"的约束 —— 检索加了相似度下限后，
            无关问题会返回空结果，此时如实声明远比编造一个像样的答案更符合预期。
            """;

    /**
     * 执行 RAG 增强对话流程
     * <p>
     * 完整流程：问题输入 → 构建过滤条件 →（登录用户）注入历史消息 →
     * QuestionAnswerAdvisor 自动检索 → LLM 生成回答 →（登录用户）回写本轮问答 →
     * 提取引用来源 → 保存对话记录 → 返回结果
     * <p>
     * <b>记忆的读写都由 advisor 在 {@code call()} 内部完成</b>，本方法只负责按 {@code userId}
     * 决定"挂不挂、用哪个会话ID"；记忆操作发生在进程内存里，失败与否本方法既不感知也不兜底。
     * <p>
     * 注意：本方法<b>同步阻塞</b>，一次调用至少要等待一次 Embedding 和一次对话生成，
     * 耗时通常在秒级，调用方需要准备足够的超时时间。
     * <p>
     * 注意：落库（{@code conversationMapper.insert}）<b>没有做异常兜底</b> ——
     * 数据库写入失败会抛出运行时异常，导致用户拿不到已经生成好的回答（而费用已经产生）；
     * 只有引用来源的 JSON 序列化做了降级处理。
     * <p>
     * 注意：落库的模型名由 {@link #resolveModelName()} 从对话模型的配置中读取，
     * <b>不再是硬编码字符串</b> —— 历史缺陷是它曾写死为 {@code deepseek-v4-flash}，
     * 与 yml 的 {@code spring.ai.openai.chat.options.model} 各自独立，导致换模型后
     * 记录里长期是旧名（实测 45 条记录全部与真实模型不符）。
     *
     * @param userId  用户ID（未登录为0）
     *                <p>
     *                取值范围：{@code >= 0}，仅用于对话记录留痕，<b>不参与检索与权限判断</b>；
     *                允许为 null（会原样落库，是否报错取决于数据库列约束）。
     * @param request 聊天请求（包含问题、会话ID、可选的知识库范围限制）
     *                <p>
     *                不可为 null，否则第 2 行取 {@code getQuestion()} 时即抛
     *                {@link NullPointerException}；{@code question} 为 null 时不会报错，
     *                而是把 null 当作问题发给模型，结果不可预期。
     *                {@code sessionId} 由调用方保证非空（Controller 已做 UUID 兜底）。
     * @return 包含 AI 回答和引用来源的响应对象
     *         <p>
     *         非 null；{@code sources} 恒为列表（可能为空），{@code answer} 来自模型首个结果，
     *         {@code sessionId} 与请求中的一致。
     * @throws NullPointerException 当请求体为 null，或模型未返回任何 Generation
     *         （{@code response.getResult()} 为 null 后仍继续调用 {@code getOutput()}）时抛出
     * @throws RuntimeException 底层 LLM 调用失败（超时、鉴权失败、限流）或对话记录落库失败时，
     *         由 Spring AI / MyBatis 原样抛出，本方法不做捕获与包装
     */
    @Override
    public ChatResponseVO chat(Long userId, ChatRequestDTO request) {
        String question = request.getQuestion();

        // 0. 企业配额前置检查 —— 必须在付费调用之前
        //    匿名访客（userId 为 0 / null）、管理员、尚未完善企业资料的账号，解析结果都是 null，
        //    此时下面两个方法均为空操作 —— 匿名链路的行为与引入配额之前完全一致。
        //    超限时这里直接抛业务异常，本次请求不会产生任何 Embedding 与对话生成费用。
        AiEnterpriseRef tenant = quotaPort.resolve(userId);
        quotaPort.assertWithinQuota(tenant);

        // 1~2. 组装本次调用（检索过滤 + 记忆 advisor）—— 与流式路径共用 specOf，
        //      两条路径的检索范围与记忆挂载规则因此不可能各自漂移
        ChatClient.ChatClientRequestSpec spec = specOf(question, request.getKbId(), memoryConversationId(userId));

        // 3. 发起调用 —— 走到这里才会真正产生 Embedding 与对话生成的费用
        ChatResponse response = spec.call().chatResponse();

        // 3a. 事后计量（企业配额）：把本次真实 token 用量累加到企业当月用量。
        //     实现内部会吞掉异常并记 warn —— 费用已经产生，不能因为写统计表失败而让用户拿不到回答。
        recordUsage(tenant, usageOf(response));

        // 4. 从 ChatResponse 中提取 LLM 生成的回答文本
        //    getResult() 取第一个 Generation；若模型一个结果都没返回，这里会 NPE
        String answer = response.getResult().getOutput().getText();

        // 5. 从元数据中提取知识库引用来源（用于前端展示引用标记）
        List<ChatResponseVO.SourceVO> sources = extractSources(response);

        // 6. 保存对话记录到数据库（便于历史查询和分析）
        //    这是"尽力而为"的留痕：回答已生成且已计费，但落库失败会中断本次返回，
        //    因此调用方不要假设"拿到回答就一定查得到记录"
        persistConversation(userId, request.getSessionId(), question, answer, sources);

        log.info("RAG 回答完成: sessionId={}, sources={}", request.getSessionId(), sources.size());
        return ChatResponseVO.builder()
                .answer(answer)
                .sources(sources)
                .sessionId(request.getSessionId())
                .build();
    }

    /**
     * 流式对话的前置检查与请求装配（不发请求、不产生费用）
     * <p>
     * <b>为什么必须与流本身拆成两步</b>：控制器一旦拿到 {@code SseEmitter}，响应类型就定死为
     * {@code text/event-stream}，再也无法返回 {@code Result{code}} —— 配额超限的用户会看到
     * 一条空流，而不是一句"本月 AI 用量已达上限"。因此所有会抛业务异常的检查都要留在这里
     * 同步完成，见 {@link ChatStreamPlan}。
     * <p>
     * 本方法与 {@link #chat} 共用 {@link #specOf}，因此两条路径的
     * 「检索过滤 + 记忆挂载」规则天然一致；差别只在最后是 {@code call()} 还是 {@code stream()}。
     *
     * @param userId  用户ID（未登录为0）
     * @param request 聊天请求
     * @return 一次性凭证，交给 {@link #stream(ChatStreamPlan)} 消费
     * @throws com.solidwaste.common.BusinessException 企业当月用量已达上限时抛出
     */
    @Override
    public ChatStreamPlan prepareStream(Long userId, ChatRequestDTO request) {
        AiEnterpriseRef tenant = quotaPort.resolve(userId);
        // 超限时在此抛出：控制器还没创建 SseEmitter，能照常返回 HTTP 200 + 业务码
        quotaPort.assertWithinQuota(tenant);

        String conversationId = memoryConversationId(userId);
        ChatClient.ChatClientRequestSpec spec = specOf(request.getQuestion(), request.getKbId(), conversationId);
        return new ChatStreamPlan(userId, request.getQuestion(), request.getSessionId(),
                tenant, conversationId, spec);
    }

    /**
     * 执行流式对话：逐片下发文本，直到模型说完或被订阅方取消
     * <p>
     * <b>取消（用户点"停止"）时的四条行为，缺一条这个功能就是假的</b>：
     * <ol>
     *   <li><b>上游真的停</b>：{@code dispose()} 的取消信号沿 Reactor 链传播到 WebClient 的响应流，
     *       到模型服务的 HTTP 连接随之关闭，模型停止生成 —— 不是"前端不显示了、服务端继续算钱"。</li>
     *   <li><b>已产生的用量照样记账</b>：流式响应的每帧 usage 是<b>累计值</b>
     *       （{@code OpenAiChatModel#stream} 用 {@code UsageCalculator.getCumulativeUsage} 逐帧累加），
     *       所以"最后收到的那一帧"就是中断时刻的真实消耗。不记账等于给"问一半就停"开了免费额度。</li>
     *   <li><b>那条提问要从记忆里撤销</b>：{@code MessageChatMemoryAdvisor#before} 在<b>订阅时</b>
     *       就把 user 消息写进记忆，而写 assistant 消息的 {@code after} 挂在聚合器的
     *       {@code doOnComplete} 上 —— 取消时不会执行。不撤销就会留下"有提问、没回答"的孤立条目，
     *       下一轮模型得对着它作答。<b>上游报错时同理</b>（{@code after} 一样不会执行），
     *       因此收尾同时覆盖 {@code CANCEL} 与 {@code ON_ERROR}。</li>
     *   <li><b>不落库</b>：{@code t_ai_conversation} 记的是"完成的一问一答"，
     *       半截回答写进去会污染历史与分析口径。</li>
     * </ol>
     * <p>
     * <b>正常结束</b>时：记账 → 落库 → 下发 {@link ChatStreamEvent#TYPE_DONE}。
     * 落库在流式路径上刻意降级为"尽力而为"（异常只记日志）：回答已一帧帧发给用户了，
     * 此时抛错只能换来一个"内容其实收到了、界面却报错"的假失败。
     *
     * @param plan {@link #prepareStream} 的返回值；冷流，每次订阅都会重新发起真实调用
     * @return 事件流；被取消后仍有收尾副作用（记账 + 撤销记忆）
     */
    @Override
    public Flux<ChatStreamEvent> stream(ChatStreamPlan plan) {
        // 全文只用以为"落库"保留一份：每一片已经通过 SSE 发给前端了
        StringBuilder answer = new StringBuilder();
        AtomicReference<List<ChatResponseVO.SourceVO>> sourcesRef = new AtomicReference<>(List.of());
        AtomicReference<Usage> usageRef = new AtomicReference<>();
        // 收尾只能做一次：正常完成与取消在极端时序下可能都触发（完成帧发出后才到达的取消）
        AtomicBoolean settled = new AtomicBoolean(false);

        Flux<ChatStreamEvent> events = plan.spec().stream().chatClientResponse()
                // 侧信道采集：引用来源在 advisor 的 context 里、用量在响应元数据里，
                // 两者都不属于"要推给前端的文本"，因此只记录、不转成帧
                .doOnNext(response -> {
                    captureSources(response, sourcesRef);
                    captureUsage(response, usageRef);
                })
                // 只把非空增量转成帧：模型偶尔会下发空片段（如仅含 role 的首帧），
                // 转发空片段只会让前端多做一次无意义的响应式更新。
                // 显式标 <ChatStreamEvent>：handle 的返回类型无法从 void lambda 里推断出来，
                // 不写会推成 Object 而编译失败
                .<ChatStreamEvent>handle((response, sink) -> {
                    String delta = textOf(response);
                    if (delta != null && !delta.isEmpty()) {
                        answer.append(delta);
                        sink.next(ChatStreamEvent.delta(delta));
                    }
                })
                // 聚合器不吞 chunk（MessageAggregator 只在 doOnNext/doOnComplete 做侧效应），
                // 所以这里拿到的仍是逐个增量，末尾不会多出一段"聚合后的重复全文"
                .concatWith(Flux.defer(() -> Flux.just(completeStream(plan, answer, sourcesRef, usageRef, settled))));

        return events.doFinally(signalType -> {
            // 取消（用户点停止 / 关页面）与失败（模型超时、网关 5xx）都必须收尾：
            // 两者都意味着"这一问没有答案"，而 user 消息在订阅时就已经写进记忆了
            if (signalType == SignalType.CANCEL || signalType == SignalType.ON_ERROR) {
                abandonStream(plan, usageRef, settled, signalType);
            }
        });
    }

    /**
     * 正常结束时的收尾：记账 → 落库 → 生成 done 帧
     * <p>
     * 用 {@code settled} 与 {@link #abortStream} 互斥，防止"完成后紧跟一个取消"
     * 导致同一笔用量被记两次、或落库之后又去撤销记忆。
     *
     * @return 要下发的 done 帧；若取消已先一步收尾，则只返回一个无副作用的 done
     */
    private ChatStreamEvent completeStream(ChatStreamPlan plan, StringBuilder answer,
                                           AtomicReference<List<ChatResponseVO.SourceVO>> sourcesRef,
                                           AtomicReference<Usage> usageRef, AtomicBoolean settled) {
        List<ChatResponseVO.SourceVO> sources = sourcesRef.get();
        if (!settled.compareAndSet(false, true)) {
            // 已由 abortStream 收尾（极窄的竞态窗口），不再重复记账与落库
            return ChatStreamEvent.done(plan.sessionId(), sources);
        }
        recordUsage(plan.tenant(), usageRef.get());
        try {
            persistConversation(plan.userId(), plan.sessionId(), plan.question(), answer.toString(), sources);
        } catch (RuntimeException e) {
            // 回答已完整下发，此处失败只能留痕：让前端把"已经完整收到"的流标成失败是错误的
            log.error("流式回答落库失败（回答已完整下发）: sessionId={}", plan.sessionId(), e);
        }
        return ChatStreamEvent.done(plan.sessionId(), sources);
    }

    /**
     * 未完场时的收尾：按已产生的用量记账、撤销那条提问、不落库
     * <p>
     * <b>失败为什么不走另一条路</b>：模型超时/报错时 {@code after} 同样不会执行，
     * 记忆里同样只剩一条孤立提问 —— 与用户主动中止的后果完全一样，因此收尾也必须一样。
     * 区别只在日志里体现（取消是正常操作，失败要能被排查到）。
     * <p>
     * 与 {@link #completeStream} 通过 {@code settled} 互斥（理由见彼处）。
     * <p>
     * 注意：本方法运行在<b>触发取消/错误的那个线程</b>上（通常是 Netty 事件循环或容器回收连接的线程），
     * 里面有一次同步的数据库删除。它很短，但确实阻塞 —— 因此不要在这里再加任何网络调用。
     *
     * @param plan       本次对话的凭证
     * @param usageRef   最后收到的那一帧（累计）用量；一帧都没收到时为 null
     * @param settled    收尾互斥标记
     * @param signalType 触发收尾的信号：{@code CANCEL} 表示用户中止，{@code ON_ERROR} 表示调用失败
     */
    private void abandonStream(ChatStreamPlan plan, AtomicReference<Usage> usageRef,
                               AtomicBoolean settled, SignalType signalType) {
        if (!settled.compareAndSet(false, true)) {
            return;
        }
        // 已产生的 token 是真实花掉的钱：不记就等于"问一半就停"可以不付费
        recordUsage(plan.tenant(), usageRef.get());
        if (plan.conversationId() != null && plan.question() != null) {
            try {
                memoryRepository.rollbackTrailingUserMessage(plan.conversationId(), plan.question());
            } catch (RuntimeException e) {
                // 撤销失败不影响用户（连接已断），但记忆里会留下一条孤立提问，必须告警
                log.warn("未完成的对话撤销记忆条目失败: conversationId={}", plan.conversationId(), e);
            }
        }
        if (signalType == SignalType.CANCEL) {
            log.info("用户中止了流式回答: sessionId={}", plan.sessionId());
        } else {
            log.warn("流式回答未能完成（上游错误），已撤销提问: sessionId={}", plan.sessionId());
        }
    }

    /**
     * 组装一次对话请求（检索过滤 + 记忆 advisor）
     * <p>
     * <b>两条路径唯一的装配入口</b>：非流式 {@link #chat} 与流式 {@link #prepareStream} 都走这里，
     * 避免出现"改了流式的检索范围、忘了非流式"这类只在一条路径上发生的偏差。
     *
     * @param question       用户问题
     * @param kbId           知识库范围；null 或 {@code <= 0} 表示不限（在整个向量库中检索）
     * @param conversationId 记忆会话ID；null 表示不挂记忆（匿名访客）
     * @return 尚未发起的请求构造器
     */
    private ChatClient.ChatClientRequestSpec specOf(String question, Long kbId, String conversationId) {
        // 如果指定了 kbId > 0，则仅在对应知识库中检索；否则在整个向量库中检索。
        // kbId 是 Long 类型，拼接进表达式不存在注入风险；kb_id 在向量索引中注册为
        // numeric 字段，因此必须写成 "kb_id == 1" 这种不加引号的数值形式才会命中
        final String filterExpr = (kbId != null && kbId > 0) ? "kb_id == " + kbId : null;

        // QuestionAnswerAdvisor 是 ChatClient 的默认 advisor，会自动完成 RAG 全流程 ——
        // 问题向量化 → 向量库检索 Top-K → 上下文增强 → LLM 生成
        ChatClient.ChatClientRequestSpec spec = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(question);

        // 可选的知识库范围过滤：过滤条件通过 advisors 的 param 传入，
        // 由 advisor 内部解析成向量库的过滤表达式。
        // FILTER_EXPRESSION 是 QuestionAnswerAdvisor 约定的上下文键名，不可改名
        if (filterExpr != null) {
            spec = spec.advisors(a -> a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, filterExpr));
        }
        // 注意：不加过滤并不等于"不检索"，advisor 依然会在整个向量库中召回 Top-K，
        // 只是跨知识库混合召回，可能把其他业务领域的片段带进上下文；
        // 相似度下限（rag.similarity-threshold）会把"不相关但恰好最近"的片段挡掉，
        // 但跨领域强相关内容仍可能混入 —— 需要严格隔离时应传 kbId

        // 多轮记忆：只有登录用户才挂 advisor。会话ID由服务端按 userId 生成，
        // 不使用前端传来的 sessionId（那个值可被冒用，见 memoryConversationId）。
        // ⚠️ 挂 advisor 与传 ConversationId 参数必须成对出现：
        // advisor 内部对该参数是硬断言（BaseChatMemoryAdvisor#getConversationId），
        // 只挂不传会直接抛异常；反过来只传不挂则是无效参数（无人读取）。
        if (conversationId != null) {
            spec = spec.advisors(chatMemoryAdvisor)
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId));
        }
        return spec;
    }

    /**
     * 把一次完整问答写入 {@code t_ai_conversation}
     * <p>
     * <b>不做异常兜底</b>：非流式路径上落库失败会中断返回（既有行为，调用方需知晓）；
     * 流式路径在调用本方法处自行 try/catch —— 两条路径对"落库失败"的处置不同是刻意的：
     * 流式的回答已经逐帧发给用户了，无法再撤回。
     * <p>
     * 引用来源的序列化失败会降级为空数组：它只是附加信息，不值得为它丢掉整条记录。
     *
     * @param userId    提问者ID
     * @param sessionId 会话ID（前端生成、服务端补齐）
     * @param question  原始问题
     * @param answer    完整回答（流式路径为所有 delta 拼接的结果）
     * @param sources   引用来源，非 null
     * @throws RuntimeException MyBatis 写入失败时原样抛出
     */
    private void persistConversation(Long userId, String sessionId, String question,
                                     String answer, List<ChatResponseVO.SourceVO> sources) {
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setSessionId(sessionId);
        conv.setQuestion(question);
        conv.setAnswer(answer);
        try {
            // 将引用来源列表序列化为 JSON 字符串存储
            conv.setSources(objectMapper.writeValueAsString(sources));
        } catch (JsonProcessingException e) {
            // 序列化失败时存储空数组，避免整个流程中断
            conv.setSources("[]");
        }
        // 模型名取自对话模型的配置（不再是硬编码），保证记录与实际使用的模型一致
        conv.setModel(resolveModelName());
        conversationMapper.insert(conv);
    }

    /**
     * 从响应里取 token 用量（取不到时返回 null）
     *
     * @param response 模型响应，可为 null
     * @return 用量对象；响应或元数据缺失时为 null
     */
    private Usage usageOf(ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return null;
        }
        return response.getMetadata().getUsage();
    }

    /**
     * 从流式响应的一帧里取增量文本
     * <p>
     * <b>为什么处处判空</b>：流式响应里存在只有元数据、没有 Generation 的帧
     * （例如末尾的用量帧），直接 {@code getResult().getOutput()} 会 NPE，
     * 而那会中断整条流 —— 用户正在看的回答会突然断在半句。
     *
     * @param response 流式响应帧，可为 null
     * @return 增量文本；该帧不含文本时返回 null
     */
    private String textOf(ChatClientResponse response) {
        if (response == null || response.chatResponse() == null) {
            return null;
        }
        ChatResponse chatResponse = response.chatResponse();
        if (chatResponse.getResult() == null || chatResponse.getResult().getOutput() == null) {
            return null;
        }
        return chatResponse.getResult().getOutput().getText();
    }

    /**
     * 采集流式响应里的引用来源
     * <p>
     * 来源写在<b>请求上下文</b>（{@code ChatClientResponse#context()}）而不是响应元数据里：
     * 流式下 {@code QuestionAnswerAdvisor#after} 只在收到 finishReason 的那一帧被调用
     * （见 {@code BaseAdvisor#adviseStream}），而上下文从 {@code before} 起就带着检索结果，
     * 因此读上下文比读某一帧的元数据更稳。
     *
     * @param response 流式响应帧，可为 null
     * @param ref      采集结果写回这里；只在真的取到非空检索结果时覆盖，
     *                 避免后续不带 context 的帧把已取到的来源冲掉
     */
    private void captureSources(ChatClientResponse response, AtomicReference<List<ChatResponseVO.SourceVO>> ref) {
        if (response == null || response.context() == null) {
            return;
        }
        Object docs = response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        if (docs instanceof List<?> list && !list.isEmpty()) {
            ref.set(toSources(list));
        }
    }

    /**
     * 采集流式响应里的 token 用量（累计值，保留最新的非空值）
     * <p>
     * 流式下每帧的 usage 是<b>累计</b>而不是增量（见 {@code OpenAiChatModel#stream} 中对
     * {@code UsageCalculator.getCumulativeUsage} 的调用），因此直接覆盖即可 ——
     * 取"最新的非零值"而不是累加，否则会成倍虚增。
     * <p>
     * 若模型服务没有返回用量（例如网关不支持 {@code stream_options.include_usage}），
     * 这里永远采不到值，最终按 0 token 记账 —— 与 {@link #recordUsage} 的既有口径一致。
     *
     * @param response 流式响应帧，可为 null
     * @param ref      用量写回这里
     */
    private void captureUsage(ChatClientResponse response, AtomicReference<Usage> ref) {
        Usage usage = usageOf(response == null ? null : response.chatResponse());
        if (usage == null) {
            return;
        }
        int prompt = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int completion = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        if (prompt > 0 || completion > 0) {
            ref.set(usage);
        }
    }

    /**
     * 清空某个用户的对话记忆（让 AI 忘记与该用户的先前对话）
     * <p>
     * <b>只清内存中的多轮上下文，不触碰 {@code t_ai_conversation} 里的历史记录</b>：
     * 落库的问答是不可变留痕，清记忆与删历史是两件事。方法不调用任何外部 API，因此不产生费用。
     * <p>
     * 匿名（{@code userId} 为 null 或 0）一律<b>不做任何操作</b>并返回 false：
     * 匿名访客本来就没有记忆；而且匿名请求可被任意发起，若能清"匿名记忆"就等于给了一个
     * 无需登录的破坏性入口。负数同样拒绝（非法身份，宁可什么都不做）。
     *
     * @param userId 用户ID，需为正数
     * @return 是否执行了清空；userId 非法时为 {@code false}
     */
    @Override
    public boolean clearMemory(Long userId) {
        String conversationId = memoryConversationId(userId);
        if (conversationId == null) {
            return false;
        }
        chatMemory.clear(conversationId);
        // 不打印 conversationId 之外的任何内容：记忆里是用户的原始问答原文，不进日志
        log.info("已清空对话记忆: userId={}", userId);
        return true;
    }

    /**
     * 计算某个用户的记忆会话ID（即"这段记忆归谁"）
     * <p>
     * <b>为什么键里是 userId 而不是前端传来的 sessionId</b>：
     * {@code sessionId} 由前端生成、写在请求体里，服务端无法验证它属于谁。
     * 若拿它当记忆键，任何人只要填上别人的 sessionId 就能让模型复述别人的对话内容 ——
     * 这是把"多轮记忆"直接变成一个越权读接口。userId 来自 JWT（由
     * {@code AiController#currentUserIdOrAnonymous} 解析），不可伪造。
     * <p>
     * <b>为什么键里不含 sessionId</b>：含了就会"每个会话一条记忆"，
     * 而前端每次刷新页面都会换一个 sessionId，内存条目随刷新无限增长且没有回收机制。
     * 只用 userId 则条目数天然有界（最多等于平台用户数）。代价是同一条记忆被该用户的所有会话共享，
     * 需要"从零开始"时必须显式调用 {@link #clearMemory(Long)}。
     *
     * @param userId 用户ID
     * @return 会话ID；{@code userId} 为 null、0 或负数（即匿名/非法身份）时返回 {@code null}，
     *         表示"该请求不挂记忆"
     */
    private String memoryConversationId(Long userId) {
        if (userId == null || userId <= 0) {
            return null;
        }
        return AiMemoryKeys.ofUser(userId);
    }

    /**
     * 提取本次响应的 token 用量并交给企业配额计量
     * <p>
     * <b>为什么用量要从响应元数据里取</b>：token 用量是模型服务端算出来的（本地无法准确复现），
     * 只能从 {@code ChatResponse.getMetadata().getUsage()} 读取。
     * 注意这里读的是<b>响应级</b>元数据，与引用来源所在的容器是同一个（都挂在 ChatResponse 上）。
     * <p>
     * <b>为什么处处判空</b>：{@code ChatResponseMetadata} 与 {@code Usage} 都可能是 null ——
     * 部分 OpenAI 兼容实现（或网关异常）不返回 usage；而 Mockito 打桩的响应里更是必然为空。
     * 取不到时按 0 记账，但请求数仍会 +1（见 {@code AiQuotaPort#recordUsage} 的约定），
     * 这样"有请求却零 token"在数据上可见，而不是完全静默。
     * <p>
     * <b>注意计量口径</b>：若本次回答触发了 function calling（工具调用），
     * 一次用户提问在服务端可能对应多次模型调用，而这里记录的是<b>最终一次响应</b>报告的用量。
     * 也就是说工具调用链路的 token 会被低估 —— 这是当前实现已知的口径限制，不是遗漏。
     * 流式路径同样受此限制：用量取自"最后收到的那一帧"的累计值，
     * 多轮内部调用（工具往返）之间不累加。
     *
     * @param tenant 本次对话归属的企业；为 null（匿名/管理员/未完善企业资料）时直接返回
     * @param usage  模型报告的 token 用量，可为 null（防御性：网关可能不返回）
     */
    private void recordUsage(AiEnterpriseRef tenant, Usage usage) {
        if (tenant == null) {
            return;
        }
        if (usage == null) {
            log.warn("模型未返回 token 用量，本次按 0 token 记账（请求数仍会 +1）: tenant={}/{}",
                    tenant.type(), tenant.id());
        }
        int promptTokens = (usage == null || usage.getPromptTokens() == null) ? 0 : usage.getPromptTokens();
        int completionTokens = (usage == null || usage.getCompletionTokens() == null) ? 0 : usage.getCompletionTokens();
        quotaPort.recordUsage(tenant, promptTokens, completionTokens);
    }

    /**
     * 解析本次对话实际使用的模型名（用于落库留痕）
     * <p>
     * 取值来源是对话模型自身的默认选项（即 {@code spring.ai.openai.chat.options.model}），
     * 因此<b>改配置即同步</b>，不存在第二处需要维护的模型名。
     * <p>
     * 本方法刻意<b>不抛异常</b>：走到这里时 LLM 已经生成完毕、费用已经产生，
     * 为了一个审计字段而丢掉已经付费的回答是不划算的；
     * 取不到时降级为 {@link #UNKNOWN_MODEL}，宁可记不准也不丢回答。
     *
     * @return 模型名
     *         <p>
     *         恒为非 null 且非空白：配置缺失、选项为 null 或读取过程抛异常时
     *         统一返回 {@link #UNKNOWN_MODEL}
     */
    private String resolveModelName() {
        try {
            ChatOptions options = chatModel.getDefaultOptions();
            String model = (options == null) ? null : options.getModel();
            if (model != null && !model.isBlank()) {
                return model;
            }
            // 选项存在但没有模型名：属于配置缺失，记 warn 以便与"provider 未回显"区分
            log.warn("对话模型未配置模型名，落库记为 {}", UNKNOWN_MODEL);
        } catch (RuntimeException e) {
            // 读取选项本身失败（例如自定义 ChatModel 实现未正确初始化）不应影响回答返回
            log.warn("读取对话模型名失败，落库记为 {}: {}", UNKNOWN_MODEL, e.toString());
        }
        return UNKNOWN_MODEL;
    }

    /**
     * 从 ChatResponse 的<b>响应级</b>元数据中提取检索到的文档引用来源
     * <p>
     * Spring AI 的 {@code QuestionAnswerAdvisor} 在 RAG 流程中检索到的文档，
     * 是回填到<b>响应级</b>元数据（{@code ChatResponse#getMetadata()}，即
     * {@code ChatResponseMetadata}）里的，键名为 {@link QuestionAnswerAdvisor#RETRIEVED_DOCUMENTS}
     * （值为 {@code "qa_retrieved_documents"}）。源码依据
     * （spring-ai-advisors-vector-store 1.1.6，{@code QuestionAnswerAdvisor#after} 第 146 行）：
     * <pre>
     * chatResponseBuilder.metadata(RETRIEVED_DOCUMENTS, chatClientResponse.context().get(RETRIEVED_DOCUMENTS));
     * </pre>
     * 而 {@code ChatResponse.Builder#metadata(String, Object)} 最终写入
     * {@code AbstractResponseMetadata#map}，因此只有 {@code response.getMetadata().get(key)} 读得到。
     * <p>
     * <b>历史缺陷（已于 2026-09-23 修复）</b>：本方法此前遍历<b>每个 Generation 自身</b>的 metadata
     * 去取该键。Generation 级与响应级是<b>两个不同的容器</b>，永远取不到，
     * 所以引用来源恒为空列表 —— 检索本身是成功的（回答确实引用了知识库内容），
     * 只是取值层级读错了。改动本方法时必须回到 advisor 源码确认写入位置，
     * 不要凭 Generation/Response 的字面语义猜测。
     * <p>
     * <b>注意（元数据取值）</b>：{@code distance} 是 Spring AI 归一化后的距离
     * （0 表示完全一致，越大越不相似），所以 {@code 1 - distance} 才是相似度；
     * 元数据中的其他字段（如 {@code kb_id}）读出来都是<b>字符串</b>，做数值运算前必须自行转换。
     *
     * @param response Spring AI ChatResponse
     *                 <p>
     *                 不可为 null，且其 {@code getMetadata()} 必须非 null
     *                 （由 {@code ChatResponse} 的构造器保证；若在测试中用 Mockito 伪造
     *                 {@code ChatResponse}，必须自行 stub {@code getMetadata()}，
     *                 否则这里会抛 {@link NullPointerException}）。
     * @return 引用来源列表，每个条目包含文件名、文本片段、相似度
     *         <p>
     *         恒为非 null 的列表：未检索到文档、元数据中不含检索结果、
     *         或检索结果不是 {@code Document} 类型时，都返回<b>空列表</b>。
     */
    private List<ChatResponseVO.SourceVO> extractSources(ChatResponse response) {
        // 检索结果写在「响应级」元数据里，而不是 Generation 级 —— 见方法注释中的源码依据
        Object docsObj = response.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        if (!(docsObj instanceof List<?> docs)) {
            // 知识库无命中属于正常业务场景，用 debug 而非 warn，避免刷错误日志；
            // 只打印「键名」不打印内容：值里可能有整段知识库原文，不宜进日志
            log.debug("响应级元数据中没有检索结果, metadataKeys={}", response.getMetadata().keySet());
            return List.of();
        }
        return toSources(docs);
    }

    /**
     * 把检索到的文档列表转成前端展示用的引用来源
     * <p>
     * 从 {@link #extractSources} 中抽出，供<b>非流式与流式两条路径共用</b>：
     * 两者取到文档的容器不同（前者在响应级元数据，后者在请求上下文），
     * 但"文档 → 来源VO"的映射规则必须完全一致，否则同一份知识库在两种模式下
     * 会显示成不同的文件名与相似度。
     *
     * @param docs 检索结果，元素可能是任意类型
     *             <p>
     *             非 {@code Document} 的元素会被<b>静默丢弃</b>：框架换实现时宁可少显示一条来源，
     *             也不能让整次回答因为 {@link ClassCastException} 而失败。
     * @return 引用来源列表；恒为非 null（无 {@code Document} 元素时为空列表）
     */
    private List<ChatResponseVO.SourceVO> toSources(List<?> docs) {
        return docs.stream()
                // 过滤出 Document 类型，再用受检的 Class#cast 转换
                // 用 instanceof 过滤而非直接强转，避免框架更换实现后抛 ClassCastException
                .filter(Document.class::isInstance)
                .map(Document.class::cast)
                .map(doc -> {
                    // 从文档元数据中提取文件名
                    // filename 能出现在这里的前提，是它已在 AiConfig#vectorStore 中注册为 tag 元数据字段；
                    // 取不到时用占位文案兜底，避免前端展示 null
                    Map<String, Object> meta = doc.getMetadata();
                    String filename = (String) meta.getOrDefault("filename", "未知文件");
                    // 从 distance 字段计算相似度（distance 越小越相似，转为 0~1 之间的相似度值）
                    // distance 已被 Spring AI 归一化到 0~1，因此 1-distance 恰好也落在 0~1；
                    // 取不到（非 Number）时保持 0.0 —— 此时 0.0 表示"没拿到分数"，不是"不相关"
                    double sim = 0.0;
                    Object simObj = meta.get("distance");
                    if (simObj instanceof Number) {
                        sim = 1.0 - ((Number) simObj).doubleValue();
                    }
                    // 截取文档片段前100字用于前端预览
                    // 只做展示裁剪，向量库中的原始内容不变；片段为 null 时保持 null 交给前端兜底
                    String snippet = doc.getText();
                    if (snippet != null && snippet.length() > 100) {
                        snippet = snippet.substring(0, 100) + "...";
                    }
                    return ChatResponseVO.SourceVO.builder()
                            .filename(filename)
                            .chunkText(snippet)
                            .similarity(sim)
                            .build();
                })
                .collect(Collectors.toList());
    }
}
