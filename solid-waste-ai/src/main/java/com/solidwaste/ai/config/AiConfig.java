package com.solidwaste.ai.config;

import java.util.List;

import com.solidwaste.ai.tool.AiTool;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.DocumentTransformer;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.redis.RedisVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.JedisPooled;

/**
 * Spring AI 配置 —— 多模型支持（DeepSeek Chat + 通义千问 Embedding）+ RAG 管道
 *
 * - DeepSeek：通过 spring.ai.openai.* 自动配置（OpenAiChatModel）
 * - 通义千问 Embedding：手动创建 OpenAiEmbeddingModel（读取自定义配置）
 * - Redis VectorStore：手动创建 RedisVectorStore Bean，连接地址 / 索引名 / 前缀 /
 *   建表开关均取自 spring.ai.vectorstore.redis.* 配置（默认 Docker Redis Stack 端口 16379）
 * <p>
 * <b>本类职责</b>：AI 模块的装配中心 —— 把「对话模型（DeepSeek）」「向量模型（通义千问）」
 * 「向量库（Redis Stack）」「文档分段器」「RAG 增强的 ChatClient」五个 Bean 拼装成一条完整管道，
 * 其余业务类只依赖注入结果，不直接 new 任何 AI 组件。
 * <p>
 * <b>关键设计：为什么要绕过 Spring AI 自动配置、改为手动建 Bean</b>
 * <ol>
 *   <li><b>两家厂商共用一个协议，但配置无法共用</b>：DeepSeek 与通义千问都提供 OpenAI 兼容接口，
 *       Spring AI 只能从 {@code spring.ai.openai.*} 生成<b>一个</b> {@code OpenAiApi}（内含 base-url 与 api-key）。
 *       若 Embedding 也走自动配置，向量化请求会被发到 DeepSeek 的地址上，因此这里用
 *       {@code spring.ai.embedding.qwen.*} 的地址与密钥<b>另建一个客户端专门用于向量化</b>。
 *       <p>
 *       <b>关键约束</b>：该客户端<b>只在 {@link #embeddingModel()} 方法内构造，不注册为容器 Bean</b>。
 *       原因是自动配置的 {@code OpenAiApi} 带 {@code @ConditionalOnMissingBean(OpenAiApi.class)}，
 *       容器里一旦出现任意同类型 Bean 它就会整体退让，于是 {@code OpenAiChatModel} 会拿到这个
 *       指向通义千问的客户端去发对话请求 —— 表现为对话 401 或「模型不存在」，
 *       且报错来源是阿里云而非 DeepSeek，非常不易定位。</li>

 *       yml 中另有 {@code spring.ai.openai.embedding.enabled=false} —— 这是 Spring AI 1.0.x 时代的写法，
 *       在 1.1.6 中该属性已不在可用属性清单里，真正生效的开关是 {@code spring.ai.model.embedding=none}；
 *       而业务实际使用的 {@code EmbeddingModel} 始终是本类提供的那个 Bean。</li>
 *   <li><b>向量库与业务 Redis 不是同一个实例</b>：业务缓存/限流走 Lettuce（{@code spring.data.redis}，
 *       本地 6380），向量库是独立的 Redis Stack（{@code REDIS_STACK_PORT}，默认 16379，需支持 RediSearch 模块）。
 *       Spring AI 的 {@code RedisVectorStoreAutoConfiguration} 带 {@code @ConditionalOnBean(JedisConnectionFactory.class)}，
 *       而本项目的连接工厂由 Lettuce 提供，该自动配置根本不会生效 —— 这正是必须手动
 *       {@code new JedisPooled(...)} 的直接原因。</li>
 *   <li><b>元数据字段必须显式注册</b>：{@code RedisVectorStore} 默认的 {@code metadataFields} 是<b>空集合</b>，
 *       只有注册过的字段才会进入索引 schema、才能用于过滤表达式、也才会在检索结果里被回填到
 *       {@code Document} 的元数据中。{@code ChatServiceImpl} 展示引用来源时读取的 {@code filename}
 *       就依赖这里的注册；漏注册会导致引用来源全部显示「未知文件」。</li>
 * </ol>
 * <p>
 * <b>使用时注意（最容易被忽略的两点）</b>
 * <ul>
 *   <li><b>改了配置不等于改了口径</b>：索引 schema 只在 {@code initializeSchema=true} 且
 *       <b>索引尚不存在</b>时创建一次。{@code index} / {@code prefix} / {@code metadataFields}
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

    /**
     * 通义千问 Embedding 配置（独立于 DeepSeek 的 API Key 和 Base URL）
     * <p>
     * 取自 {@code spring.ai.embedding.qwen.api-key}，通常由环境变量 {@code QWEN_API_KEY} 提供。
     * 该属性<b>没有默认值</b>（占位符未写 {@code :默认值}），若环境变量与 yml 都未提供，
     * 应用会在启动阶段因占位符无法解析而直接失败 —— 这是刻意的快速失败，
     * 避免带着无效密钥运行到第一次向量化才报错。
     */
    @Value("${spring.ai.embedding.qwen.api-key}")
    private String qwenApiKey;

    /**
     * 通义千问 Embedding 接口地址
     * <p>
     * 取值来自 yml 的 {@code spring.ai.embedding.qwen.base-url}，
     * 默认指向阿里云百炼的 OpenAI 兼容入口（{@code https://dashscope.aliyuncs.com/compatible-mode}）。
     * 该地址与 DeepSeek 的 base-url 完全不同，<b>两者不可互换</b>。
     */
    @Value("${spring.ai.embedding.qwen.base-url}")
    private String qwenBaseUrl;

    /**
     * 通义千问 Embedding 模型名
     * <p>
     * 默认 {@code text-embedding-v3}。注意：<b>更换 Embedding 模型会使已有向量全部失效</b> ——
     * 不同模型的向量维度与语义空间都不一致，新旧向量混在同一个索引里检索结果会明显劣化，
     * 换模型必须清空索引并重新入库全部文档。
     */
    @Value("${spring.ai.embedding.qwen.model:text-embedding-v3}")
    private String qwenModel;

    /**
     * Redis 向量库连接配置 —— 与 application.yml 的 spring.ai.vectorstore.redis.* 对齐。
     *
     * 此前这些值被硬编码在 vectorStore() 方法体里，导致 yml 中对应的配置项全部失效
     * （改配置不生效的隐性陷阱）。现改为统一从配置读取，yml 为唯一事实来源。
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
     */
    @Value("${spring.ai.vectorstore.redis.index:solid-waste-rag}")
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
     * 通义千问 EmbeddingModel —— 用于文档向量化和问题向量化
     * <p>
     * 文档入库与用户提问<b>共用同一个向量模型</b>，这是 RAG 能检索到结果的前提：
     * 双方必须在同一语义空间、同一向量维度上，换其中一端就会导致「检索永远为空」。
     * <p>
     * <b>为什么在这里 {@code new OpenAiApi} 而不是做成 Bean</b>：
     * 自动配置的 {@code OpenAiApi}（指向 DeepSeek）带 {@code @ConditionalOnMissingBean(OpenAiApi.class)}，
     * 容器中只要存在任意同类型的 Bean，它就会退让 —— 而 {@code OpenAiChatModel} 是按类型注入的，
     * 于是会误用这个指向通义千问的客户端去发对话请求，导致 AI 客服始终失败
     * （报错来自阿里云，而不是 DeepSeek，排查时极易误判为「key 无效」）。
     * 因此向量侧的客户端只在方法内部构造、不进入容器，让对话侧的自动配置保持完好。
     * <p>
     * 该客户端不设置额外请求头与超时，全部沿用 Spring AI 默认值。
     *
     * @return 使用 {@code MetadataMode.EMBED} 模式的 Embedding 模型
     *         <p>
     *         {@code MetadataMode.EMBED} 表示<b>只把正文送去向量化、不把元数据拼进文本</b>，
     *         避免元数据内容影响向量语义；该实例线程安全，可被向量库与检索流程并发复用。
     */
    @Bean
    public EmbeddingModel embeddingModel() {
        OpenAiApi qwenApi = OpenAiApi.builder()
                .baseUrl(qwenBaseUrl)
                .apiKey(qwenApiKey)
                .build();
        return new OpenAiEmbeddingModel(qwenApi,
                MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder()
                        .model(qwenModel)
                        .build());
    }

    /**
     * Redis Stack 向量存储 —— 持久化到 Docker Redis Stack
     * 手动创建 RedisVectorStore（绕过自动配置，直接使用 JedisPooled）
     * <p>
     * 连接、索引名、key 前缀、是否建 schema 全部取自 {@code spring.ai.vectorstore.redis.*}，
     * 并额外注册三个业务元数据字段，使按知识库/文档过滤检索成为可能。
     *
     * @param embeddingModel 向量模型
     *                       <p>
     *                       由 Spring 注入（即 {@link #embeddingModel()} 的产物），不可为 null。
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
}
