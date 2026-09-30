package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.chat.ChatService;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.entity.AiConversation;
import com.solidwaste.ai.mapper.AiConversationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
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
 *   <li><b>无状态、可并发</b>：本类不持有任何可变实例字段，三个依赖都是单例 Bean，
 *       因此可以被多个请求线程同时调用；对话上下文（历史消息）<b>不在内存中保留</b>，
 *       进程重启不影响后续对话。</li>
 *   <li><b>没有多轮记忆</b>：{@code sessionId} 只是落库时的分组标识，
 *       既没有 ChatMemory advisor，也没有把历史问答回填进提示词，
 *       因此每一轮提问都是<b>独立的一次 RAG</b>，"那它呢？"这类指代性问题无法被理解。</li>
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
     * 无法确定模型名时的落库占位值
     * <p>
     * 刻意不用"某个具体模型名"兜底：那样会把"读不到配置"伪装成"用的是这个模型"，
     * 与本次修复要消除的失真问题同类。{@code unknown} 是一个一眼能看出"没取到"的值。
     */
    private static final String UNKNOWN_MODEL = "unknown";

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
     * 完整流程：问题输入 → 构建过滤条件 → QuestionAnswerAdvisor 自动检索 →
     * LLM 生成回答 → 提取引用来源 → 保存对话记录 → 返回结果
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

        // 1. 构建检索过滤条件（可选知识库范围限制）
        // 如果指定了 kbId > 0，则仅在对应知识库中检索；否则在整个向量库中检索
        // kbId 是 Long 类型，拼接进表达式不存在注入风险；kb_id 在向量索引中注册为
        // numeric 字段，因此必须写成 "kb_id == 1" 这种不加引号的数值形式才会命中
        final String filterExpr = (request.getKbId() != null && request.getKbId() > 0)
                ? "kb_id == " + request.getKbId()
                : null;

        // 2. 调用 ChatClient，QuestionAnswerAdvisor 自动完成 RAG 全流程：
        //    问题向量化 → 向量库检索 Top-K → 上下文增强 → LLM 生成
        //    分成两个分支只是因为"带过滤"与"不带过滤"的传参方式不同：
        //    过滤条件通过 advisors 的 param 传入，advisor 内部再解析成向量库的过滤表达式
        ChatResponse response;
        if (filterExpr != null) {
            // 带知识库范围过滤的 RAG 调用
            // FILTER_EXPRESSION 是 QuestionAnswerAdvisor 约定的上下文键名，不可改名
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(question)
                    .advisors(a -> a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, filterExpr))
                    .call()
                    .chatResponse();
        } else {
            // 无过滤条件的全局 RAG 调用
            // 注意：不加过滤并不等于"不检索"，advisor 依然会在整个向量库中召回 Top-K，
            // 只是跨知识库混合召回，可能把其他业务领域的片段带进上下文；
            // 相似度下限（rag.similarity-threshold）会把"不相关但恰好最近"的片段挡掉，
            // 但跨领域强相关内容仍可能混入 —— 需要严格隔离时应传 kbId
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(question)
                    .call()
                    .chatResponse();
        }

        // 3. 从 ChatResponse 中提取 LLM 生成的回答文本
        //    getResult() 取第一个 Generation；若模型一个结果都没返回，这里会 NPE
        String answer = response.getResult().getOutput().getText();

        // 4. 从元数据中提取知识库引用来源（用于前端展示引用标记）
        List<ChatResponseVO.SourceVO> sources = extractSources(response);

        // 5. 保存对话记录到数据库（便于历史查询和分析）
        //    这是"尽力而为"的留痕：回答已生成且已计费，但落库失败会中断本次返回，
        //    因此调用方不要假设"拿到回答就一定查得到记录"
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setSessionId(request.getSessionId());
        conv.setQuestion(question);
        conv.setAnswer(answer);
        try {
            // 将引用来源列表序列化为 JSON 字符串存储
            conv.setSources(objectMapper.writeValueAsString(sources));
        } catch (JsonProcessingException e) {
            // 序列化失败时存储空数组，避免整个流程中断
            // 引用来源只是附加信息，不值得为它丢掉整条对话记录
            conv.setSources("[]");
        }
        // 模型名取自对话模型的配置（不再是硬编码），保证记录与实际使用的模型一致
        conv.setModel(resolveModelName());
        conversationMapper.insert(conv);

        log.info("RAG 回答完成: sessionId={}, sources={}", request.getSessionId(), sources.size());
        return ChatResponseVO.builder()
                .answer(answer)
                .sources(sources)
                .sessionId(request.getSessionId())
                .build();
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
