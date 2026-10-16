package com.solidwaste.ai.config;

import java.util.List;

import com.solidwaste.ai.tool.AiTool;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.DocumentTransformer;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.redis.RedisVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.JedisPooled;

/**
 * Spring AI 配置 —— 多厂商模型装配（DeepSeek 对话 + 通义千问向量化）+ RAG 管道
 *
 * - DeepSeek（对话）：Spring AI <b>自动配置</b>（{@code OpenAiChatAutoConfiguration}）
 * - 通义千问（向量化）：Spring AI <b>自动配置 + per-model 连接覆盖</b>
 *   （{@code spring.ai.openai.embedding.base-url/api-key}）
 * - Redis VectorStore：<b>本类手动创建</b>，连接地址 / 索引名 / 前缀 / 建表开关取自
 *   {@code spring.ai.vectorstore.redis.*}（默认 Docker Redis Stack 端口 16379）
 * <p>
 * <b>本类职责</b>：保留「向量库（Redis Stack）」「文档分段器」「RAG 增强的 ChatClient」
 * 「对话记忆」「记忆 advisor」五个 Bean，两个模型都交给自动配置。
 * 其余业务类只依赖注入结果，不直接 new 任何 AI 组件。
 * <p>
 * <b>关键设计：为什么只有向量库必须手动建，两个模型却都不用</b>
 * （下列依据均来自 Spring AI <b>1.1.6</b> 源码，而不是经验之谈）
 * <ol>
 *   <li><b>向量库：自动配置在本项目里不可能生效，而且生效也缺能力</b>
 *       <ul>
 *         <li>{@code RedisVectorStoreAutoConfiguration} 类上带
 *             {@code @ConditionalOnBean(JedisConnectionFactory.class)}（源码第 52 行），
 *             而本项目的连接工厂由 <b>Lettuce</b> 提供（{@code spring.data.redis}），
 *             容器里没有 {@code JedisConnectionFactory}，该自动配置直接不匹配。</li>
 *         <li>它就算匹配也用不了：host/port 是从 {@code JedisConnectionFactory} 里读的（第 84-85 行），
 *             而应用的 {@code spring.data.redis} 指向<b>业务库 6380</b>，会把向量库（16379）与业务缓存混为一谈。</li>
 *         <li>最关键的是 {@code RedisVectorStoreProperties} 只暴露 {@code indexName}/{@code prefix}，
 *             <b>没有 metadata-fields</b>；而 {@code kb_id}/{@code doc_id}/{@code filename} 这三个
 *             元数据字段是本项目的命脉（按知识库过滤检索、引用来源显示文件名全靠它，
 *             漏注册会让引用来源全变成「未知文件」）。<b>只有手工 builder 能注册它们。</b></li>
 *       </ul></li>
 *   <li><b>两个模型：都能走自动配置</b>。1.1.6 的
 *       {@code OpenAIAutoConfigurationUtil#resolveConnectionProperties} 会<b>优先取 per-model 的连接属性</b>
 *       （源码第 38-41 行：{@code modelProperties.getBaseUrl()} / {@code getApiKey()} 非空就用它，
 *       否则回退到 {@code spring.ai.openai.base-url} / {@code api-key}），断言文案里也写明可用
 *       {@code spring.ai.openai.<modelType>.base-url}。因此「对话走 DeepSeek、向量化走阿里云」
 *       只需要配置，<b>不需要第二个客户端 Bean</b>。</li>
 * </ol>
 * <p>
 * <b>⚠️ 历史坑（已随本次迁移消除，但换个写法就会回来）</b>：本类曾经手动 {@code new OpenAiApi(...)}
 * 构造向量化客户端，并<b>刻意不注册成 Bean</b> —— 因为
 * {@code OpenAiChatAutoConfiguration#openAiApi()} 带 {@code @ConditionalOnMissingBean}（第 66 行），
 * 而 {@code openAiChatModel(OpenAiApi openAiApi, ...)} 是<b>按类型注入</b>的（第 88 行）：
 * 容器里一旦出现任意 {@code OpenAiApi} Bean，自动配置就退让，对话请求会打到阿里云上，
 * 报错来源还是阿里云，极易被误判成「key 无效」。
 * 现在两个模型各自由自动配置构造私有的 {@code OpenAiApi}（框架自己也这么干 —— 见
 * {@code OpenAiEmbeddingAutoConfiguration} 第 69 行把 {@code OpenAiApi} 建成方法内局部变量），
 * 这个陷阱随之消失。<b>若将来又要在本类里声明 {@code OpenAiApi} 类型的 Bean，请先回到这一段。</b>
 * <p>
 * <b>使用时注意（最容易被忽略的两点）</b>
 * <ul>
 *   <li><b>改了配置不等于改了口径</b>：索引 schema 只在 {@code initializeSchema=true} 且
 *       <b>索引尚不存在</b>时创建一次。{@code index-name} / {@code prefix} / {@code metadataFields}
 *       一旦变更，已存在的索引不会被重建，必须手工 {@code FT.DROPINDEX} 删掉索引并重新上传文档，
 *       否则会继续沿用旧 schema（表现为过滤报错或过滤结果为空）。</li>
 *   <li>本类持有 {@code @Value} 注入的配置字段，属于<b>启动期一次性读取</b>；
 *       这些值不参与 Spring Cloud 配置热刷新，改配置后需重启应用。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.knowledge.impl.KnowledgeServiceImpl 写入向量的一端
 * @see com.solidwaste.ai.chat.impl.ChatServiceImpl 检索向量的一端
 */
@Configuration
public class AiConfig {

    /*
     * 说明：通义千问 Embedding 的配置（base-url / api-key / 模型名 / metadata-mode）
     * 自 2026-09-30 起全部交给 Spring AI 自动配置，键名为 spring.ai.openai.embedding.*
     * —— 见 application.yml 与本类类注释「为什么只有向量库必须手动建」。
     *
     * 这里不再持有任何 @Value 字段，也不再声明 EmbeddingModel Bean：
     * 容器中的 EmbeddingModel 由 OpenAiEmbeddingAutoConfiguration 提供，它通过
     * OpenAIAutoConfigurationUtil 优先读取 embedding 专属的 base-url/api-key，
     * 因此「向量化走阿里云、对话走 DeepSeek」互不影响，也不存在
     * 「别把 OpenAiApi 注册成 Bean」这条隐性纪律了。
     *
     * 迁移时必须一起满足的三个条件（否则会静默出问题）：
     *   1) spring.ai.openai.embedding.base-url / api-key 必须显式给出，
     *      否则会跟着对话一起打到 DeepSeek 上（表现为向量化 401 或「模型不存在」）；
     *   2) spring.ai.openai.embedding.options.model 必须是 text-embedding-v3，
     *      否则框架默认 text-embedding-ada-002（维度与语义空间都变，表现为「检索永远为空」）；
     *   3) spring.ai.openai.embedding.metadata-mode 必须是 embed（框架默认也是 embed），
     *      它决定「只把正文送去向量化」，改它等于改变向量语义。
     */

    /**
     * Redis 向量库连接配置 —— 与 application.yml 的 spring.ai.vectorstore.redis.* 对齐。
     *
     * 此前这些值被硬编码在 vectorStore() 方法体里，导致 yml 中对应的配置项全部失效
     * （改配置不生效的隐性陷阱）。现改为统一从配置读取，yml 为唯一事实来源。
     * <p>
     * <b>注意 host / port 是本项目自定义的键</b>：1.1.6 的 {@code RedisVectorStoreProperties}
     * 里并没有这两个属性（框架是从 {@code JedisConnectionFactory} 取 host/port 的，
     * 而本项目刻意不创建那个工厂，见类注释）。它们之所以仍放在
     * {@code spring.ai.vectorstore.redis.*} 下，只是为了"向量库配置集中在一处"，
     * 并不代表框架会识别它们 —— 读取方始终是本类。
     */
    @Value("${spring.ai.vectorstore.redis.host:localhost}")
    private String vectorStoreHost;

    /**
     * Redis Stack 端口，默认 16379
     * <p>
     * 由 profile 提供（dev 读 {@code REDIS_STACK_PORT}）。<b>该端口与业务 Redis（本地 6380）不同</b>：
     * 向量库需要 Redis Stack 提供 RediSearch 模块，普通 Redis 镜像不具备该能力，
     * 填错会表现为启动时建索引失败或检索时报「unknown command FT.SEARCH」。
     */
    @Value("${spring.ai.vectorstore.redis.port:16379}")
    private int vectorStorePort;

    /**
     * 向量索引名，默认 {@code solid-waste-rag}
     * <p>
     * 对应 RediSearch 的索引（{@code FT.CREATE} 的第一个参数），与 key 前缀共同决定"数据存放在哪"。
     * 注意：索引一旦创建就不会被本配置重建，改名后旧索引仍在 Redis 中占着数据。
     * <p>
     * 键名用 {@code index-name} 是为了与 1.1.6 的 {@code RedisVectorStoreProperties#indexName}
     * 保持一致（此前叫 {@code index}，是项目自造的名字，容易让人以为
     * {@code spring.ai.vectorstore.redis.index} 是框架属性 —— 框架里并没有这个键）。
     */
    @Value("${spring.ai.vectorstore.redis.index-name:solid-waste-rag}")
    private String vectorStoreIndex;

    /**
     * 向量 key 前缀，默认 {@code kb:}
     * <p>
     * 用于隔离同一 Redis 实例中的其他数据，并作为"文档ID → Redis key"的拼接前缀。
     * 检索结果回填文档ID时会<b>去掉该前缀</b>，因此改动前缀只影响新写入的数据，
     * 旧数据不会随之迁移，会导致同一索引里两套前缀并存。
     */
    @Value("${spring.ai.vectorstore.redis.prefix:kb:}")
    private String vectorStorePrefix;

    /**
     * 是否自动创建索引 schema，默认 true
     * <p>
     * 为 true 时只在<b>索引不存在</b>的情况下执行建索引；为 false 则要求索引已由外部预先创建，
     * 否则写入虽然成功但检索会失败（数据存在、索引缺失）。
     */
    @Value("${spring.ai.vectorstore.redis.initialize-schema:true}")
    private boolean vectorStoreInitializeSchema;

    /**
     * RAG 检索返回的最大片段数（Top-K）
     * <p>
     * 取自 {@code rag.top-k}，默认 3。该值此前<b>写死在代码里</b>（{@code topK(3)}），
     * 调整召回条数必须改代码并重新编译；现在提高到配置层。
     * 调大能提升召回率，但每多一条就多一份上下文 token（直接对应费用与延迟）。
     */
    @Value("${rag.top-k:3}")
    private int ragTopK;

    /**
     * RAG 检索的相似度下限（0~1，越大越严格）
     * <p>
     * 取自 {@code rag.similarity-threshold}，默认 0.5。
     * <p>
     * <b>为什么必须设置</b>：Spring AI 的 {@code SearchRequest} 默认值是
     * {@code SIMILARITY_THRESHOLD_ACCEPT_ALL}（即 0，<b>全部接受</b>），
     * 意味着"今天天气怎么样"这类与知识库毫无关系的问题，也会被硬塞进 3 个
     * 最相似（但实际不相关）的片段；再叠加系统提示词里"优先引用知识库内容"的要求，
     * 等于鼓励模型拿无关材料编造答案。设为下限后，不相关的问题会检索为空，
     * 由提示词中的"无依据须声明"分支接管。
     * <p>
     * 注意：该阈值与 Embedding 模型强相关（本项目用 {@code text-embedding-v3}）。
     * <b>换 Embedding 模型必须重新标定此值</b>：不同模型的相似度分布不可直接比较，
     * 沿用旧阈值会表现为"检索永远为空"或"阈值形同虚设"。
     */
    @Value("${rag.similarity-threshold:0.5}")
    private double ragSimilarityThreshold;

    /**
     * 对话记忆窗口长度（最多保留多少条消息），取自 {@code ai.memory.max-messages}，默认 10
     * <p>
     * 窗口计量单位是<b>消息条数而不是问答轮数</b>：一轮问答会产生 1 条 user + 1 条 assistant，
     * 因此默认 10 约等于"记得最近 5 轮"。另外系统消息永不淘汰
     * （{@code MessageWindowChatMemory#process} 第 103 行：遇到 {@code SystemMessage} 直接保留），
     * 因此实际可用的问答轮数不会被系统消息挤占。
     * <p>
     * 取值过小（&lt; 4）记忆基本形同虚设 —— 刚写完的问答立刻被挤出窗口；
     * 取值过大则每一轮都要把更多历史拼进提示词，直接增加 token 费用与响应延迟。
     */
    @Value("${ai.memory.max-messages:10}")
    private int chatMemoryMaxMessages;

    /**
     * Redis Stack 向量存储 —— 持久化到 Docker Redis Stack
     * 手动创建 RedisVectorStore（绕过自动配置，直接使用 JedisPooled）
     * <p>
     * 连接、索引名、key 前缀、是否建 schema 全部取自 {@code spring.ai.vectorstore.redis.*}，
     * 并额外注册三个业务元数据字段，使按知识库/文档过滤检索成为可能。
     * <p>
     * <b>这是本项目唯一必须手动创建的 AI Bean</b>，两条理由见类注释：
     * 自动配置带 {@code @ConditionalOnBean(JedisConnectionFactory.class)}（本项目用 Lettuce，永不匹配），
     * 且 {@code RedisVectorStoreProperties} 没有 metadata-fields 属性。
     *
     * @param embeddingModel 向量模型
     *                       <p>
     *                       由 Spring AI <b>自动配置</b>注入（{@code OpenAiEmbeddingAutoConfiguration}
     *                       产出的 {@code OpenAiEmbeddingModel}），不可为 null。
     *                       它的连接走 {@code spring.ai.openai.embedding.base-url/api-key}（阿里云），
     *                       与对话模型的连接互不影响。
     *                       向量库在 {@code add} / {@code similaritySearch} 时都会调用它，
     *                       因此 Embedding 接口不可用时，读写向量都会失败。
     * @return 以 {@code VectorStore} 为声明类型的 Redis 向量库实例
     *         <p>
     *         声明为接口类型是刻意的：业务类只依赖 {@code VectorStore} 抽象，
     *         将来更换向量库实现（如 Milvus）时无需改动注入点。
     * @throws RuntimeException 本方法体内只做对象组装，{@code new JedisPooled} 也不会立即建立物理连接
     *         （连接池按需创建），因此 Redis Stack 未启动时<b>方法本身不会抛异常</b>，
     *         故障通常延后到第一次写入或检索时才以连接异常的形式暴露；
     *         但 {@code RedisVectorStore} 会在初始化回调中按需建索引，
     *         若配置了 {@code initializeSchema=true} 且 Redis 不可达，容器启动阶段就会失败。
     */
    @Bean
    public VectorStore vectorStore(EmbeddingModel embeddingModel) {
        // 直接 new JedisPooled 建立连接池：Jedis 是 Redis Stack 客户端的常见选择，
        // 且不受 Spring AI 自动配置（依赖 JedisConnectionFactory）的约束
        JedisPooled jedisPooled = new JedisPooled(vectorStoreHost, vectorStorePort);
        return RedisVectorStore.builder(jedisPooled, embeddingModel)
                .indexName(vectorStoreIndex)
                .prefix(vectorStorePrefix)
                .initializeSchema(vectorStoreInitializeSchema)
                // 注册元数据字段，使 kb_id/doc_id/filename 可过滤检索
                // 字段类型选择依据：kb_id/doc_id 参与等值过滤，用 numeric；
                // filename 用于展示与按文件名过滤，用 tag（不分词的精确匹配）
                .metadataFields(
                        RedisVectorStore.MetadataField.numeric("kb_id"),
                        RedisVectorStore.MetadataField.numeric("doc_id"),
                        RedisVectorStore.MetadataField.tag("filename")
                )
                .build();
    }

    /**
     * 文档分段器 —— 替代手写的 DocumentParser.chunk()
     * chunkSize=500, overlap=100
     * <p>
     * 返回类型声明为 {@code DocumentTransformer} 而不是具体实现类，
     * 使 {@code KnowledgeServiceImpl} 只依赖"能把文档切小"这一能力，便于替换分段策略。
     * <p>
     * 注意：{@code withChunkSize} 的单位是 <b>token（近似值）</b>而不是字符，
     * 这里注释中的 "overlap=100" 是历史描述 —— 本实现采用的是 TokenTextSplitter 的
     * 段落/句子边界切分策略，<b>并未显式配置 overlap</b>，切分点由分隔符与最小块阈值共同决定。
     *
     * @return 无状态的分段器，可被并发复用；每次 {@code apply} 都会产生新的 Document 列表，
     *         不会修改入参文档
     */
    @Bean
    public DocumentTransformer textSplitter() {
        return TokenTextSplitter.builder()
                // 目标块大小 500 token，控制单块的检索粒度与送入 LLM 的上下文体积
                .withChunkSize(500)
                // 小于 100 字符的碎片会被尝试与相邻块合并，避免产生无意义的短片段
                .withMinChunkSizeChars(100)
                // 少于 10 个字符的块直接不参与向量化（通常是页眉页脚等噪声）
                .withMinChunkLengthToEmbed(10)
                // 单文档最多切 10000 块，是防御性上限：防止超大文件把 Embedding 额度打满
                .withMaxNumChunks(10000)
                // 保留分隔符，使切分后的文本读起来仍保有段落结构
                .withKeepSeparator(true)
                .build();
    }

    /**
     * ChatClient —— 预配置 RAG 管道（QuestionAnswerAdvisor 自动处理 检索+增强+生成）
     * ChatModel 由 Spring AI 自动注入（DeepSeek OpenAiChatModel）
     * <p>
     * 这里是整个 RAG 的"总装线"：把 DeepSeek 对话模型与 Redis 向量库通过
     * {@code QuestionAnswerAdvisor} 绑定，后续调用方只需 {@code prompt().user(问题).call()}，
     * 检索、上下文拼装、生成三步会自动完成。
     * <p>
     * 同时把容器中<b>所有 {@link AiTool} 实现</b>注册为可调用工具（function calling），
     * 使 AI 能从"只会答知识库"扩展到"能查平台真实数据"。工具由业务模块提供，
     * 本模块通过标记接口收集，因此<b>新增工具不需要改这里</b>。
     *
     * @param chatModel   对话模型
     *                    <p>
     *                    由 Spring AI 自动配置提供（{@code spring.ai.openai.*} → DeepSeek），
     *                    不可为 null；模型名、温度、max-tokens 均在 yml 中配置，本类不覆盖。
     * @param vectorStore 向量库
     *                    <p>
     *                    即 {@link #vectorStore(EmbeddingModel)} 的产物，不可为 null；
     *                    注入的是接口类型，因此本方法对具体向量库实现无感知。
     * @param aiTools     所有 AI 工具实现
     *                    <p>
     *                    由 Spring 收集（可能为空列表，注入空集合不会报错）。
     *                    工具一旦注册，模型就能<b>自主决定</b>是否调用、调用几次，
     *                    因此对匿名接口暴露的工具必须是只读、无副作用、不含个人数据的，
     *                    详见 {@link AiTool} 的安全约束。
     * @return 带默认 advisor 与默认工具的 ChatClient 实例
     *         <p>
     *         单例、线程安全；<b>默认 advisor 会让每一次对话都发生一次向量检索</b>，
     *         即使问题与知识库无关 —— 这既是 RAG 的能力，也是每次对话都产生
     *         Embedding 调用与检索开销的原因。
     *         <p>
     *         召回条数与相似度下限分别取自 {@code rag.top-k}（默认 3）与
     *         {@code rag.similarity-threshold}（默认 0.5），<b>均不再写死在代码里</b>。
     *         低于阈值的片段会被直接丢弃，因此"知识库没有相关内容"时检索结果为空，
     *         这是期望行为而非故障。
     */
    @Bean
    public ChatClient chatClient(ChatModel chatModel, VectorStore vectorStore, List<AiTool> aiTools) {
        return ChatClient.builder(chatModel)
                // 默认 advisor：每次调用都会先去向量库召回 Top-K 片段，再拼进提示词
                .defaultAdvisors(
                        QuestionAnswerAdvisor.builder(vectorStore)
                                // 同时约束"最多召回几条"与"至少要多相似"，两者都由 rag.* 配置控制
                                .searchRequest(SearchRequest.builder()
                                        .topK(ragTopK)
                                        .similarityThreshold(ragSimilarityThreshold)
                                        .build())
                                .build()
                )
                // 默认工具：平台统计等只读能力，使模型能回答"平台上有多少…"这类问题。
                // 传空数组是合法且安全的（等于"本次没有任何工具可用"）
                .defaultTools(aiTools.toArray())
                .build();
    }

    /**
     * 对话记忆 —— 按会话ID隔离的消息窗口，消息<b>落库</b>（{@code t_ai_memory_message}）
     * <p>
     * 这是「AI 能不能记住上一轮」的唯一开关，由 {@link #chatMemoryAdvisor(ChatMemory)} 消费。
     * 窗口长度仍由 {@code ai.memory.max-messages} 控制（默认 10 条 ≈ 最近 5 轮）；
     * <b>窗口之外的旧消息不会被删除</b>，只是不拼进提示词 —— 它们仍留在库里可查、可被转交。
     * <p>
     * <b>为什么从进程内存换成数据库</b>：内存版本重启即清空、多实例不共享，
     * 而且无法实现「离职员工的记忆转交给同事」—— 转交本质上就是改写一份能被查到、能被改写的上下文。
     * 因此这里注入 {@link com.solidwaste.ai.memory.MybatisChatMemoryRepository}
     * （MyBatis 实现，见其 javadoc 里的取舍说明），而不是框架自带的
     * {@code InMemoryChatMemoryRepository}；<b>调用方无需改动</b>，
     * {@code ChatServiceImpl} 只依赖 {@link ChatMemory} 抽象。
     * <p>
     * <b>⚠️ 读取上限与窗口长度是两个配置</b>：仓储一次最多读回
     * {@code ai.memory.max-persisted} 条（默认 50），再由窗口截到 {@code max-messages} 条。
     * 前者影响查询开销，后者影响 token 费用。
     * <p>
     * <b>⚠️ 与自动配置的关系</b>：1.1.6 的 {@code ChatMemoryAutoConfiguration#chatMemory}
     * 带 {@code @ConditionalOnMissingBean}，而用户配置先于自动配置注册，所以本 Bean 生效。
     * 注意这也意味着<b>删掉本方法不会报错</b>，只是窗口长度会悄悄变成框架默认的 20 条。
     */
    @Bean
    public ChatMemory chatMemory(ChatMemoryRepository chatMemoryRepository) {
        return MessageWindowChatMemory.builder()
                .maxMessages(chatMemoryMaxMessages)
                .chatMemoryRepository(chatMemoryRepository)
                .build();
    }

    /**
     * 对话记忆 advisor —— 把历史消息拼进提示词，并把本轮问答写回记忆
     * <p>
     * <b>刻意不放进 {@link #chatClient} 的 {@code defaultAdvisors}</b>，原因是该 advisor 对
     * "会话ID"参数是<b>硬断言</b>：{@code BaseChatMemoryAdvisor#getConversationId} 第 38-39 行为
     * {@code Assert.notNull(context.get(ChatMemory.CONVERSATION_ID), "conversationId cannot be null")}。
     * 即"注册了就必须每次传会话ID，否则调用直接抛异常"。而本项目的对话接口是<b>匿名可访问</b>的
     * 公开接口：若默认注册，匿名提问会 500；若给匿名请求随便编一个会话ID，
     * 则所有匿名访客共用一个记忆（互相串话），且会话条目无上限增长。
     * 因此改为<b>按请求决定是否挂载</b> —— 见 {@code ChatServiceImpl#chat}，只有登录用户才挂。
     * <p>
     * 顺序沿用框架默认（{@code Advisor.DEFAULT_CHAT_MEMORY_PRECEDENCE_ORDER} =
     * {@code Integer.MIN_VALUE + 1000}），排在 {@code QuestionAnswerAdvisor}（order = 0）<b>之前</b>。
     * <b>这个顺序是正确的，不要"顺手"对调</b>：先注入历史，随后检索仍以"当前问题"为查询
     * （{@code QuestionAnswerAdvisor#before} 第 111 行取 {@code prompt().getUserMessage()}，
     * 即<b>最后</b>一条 user 消息，历史消息排在它之前，所以检索不会被历史带偏）；
     * 同时记忆里写入的是<b>未经检索增强的原始问题</b>，而不是拼了知识库片段的完整提示词。
     * <p>
     * 说明：记忆内容以明文保存在 MySQL（{@code t_ai_memory_message}）中，无加密、无过期时间；
     * 与内存版本的差别是<b>重启不再丢失</b>，且可以被一键清空、被企业管理员在<b>同企业内转交</b>
     * （见 {@code com.solidwaste.ai.memory.AiMemoryTransferPort}）。
     */
    @Bean
    public MessageChatMemoryAdvisor chatMemoryAdvisor(ChatMemory chatMemory) {
        return MessageChatMemoryAdvisor.builder(chatMemory).build();
    }
}
