package com.solidwaste.ai.knowledge.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.solidwaste.ai.entity.KnowledgeBase;
import com.solidwaste.ai.entity.KnowledgeDocument;
import com.solidwaste.ai.knowledge.KnowledgeService;
import com.solidwaste.ai.mapper.KnowledgeBaseMapper;
import com.solidwaste.ai.mapper.KnowledgeDocumentMapper;
import com.solidwaste.common.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.document.DocumentTransformer;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 知识库管理服务实现 —— 基于 Spring AI VectorStore + TikaDocumentReader
 * <p>
 * 提供知识库的完整生命周期管理，以及文档上传处理的全流程自动化：
 * <ol>
 *   <li><b>文档解析</b>：使用 Apache Tika 解析 PDF/Word/TXT/HTML 等多种格式</li>
 *   <li><b>智能分段</b>：使用 TokenTextSplitter 按语义边界切分文本（chunkSize=500, overlap=100）</li>
 *   <li><b>向量化</b>：通过通义千问 Embedding 模型将文本转为向量</li>
 *   <li><b>持久存储</b>：存入 Redis VectorStore，支持元数据过滤检索</li>
 * </ol>
 * <p>
 * 使用 @Service 注册为 Spring Bean，@Transactional 确保知识库和文档的删除操作事务一致性。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>两个存储、两套事务语义</b>：MySQL 侧受 {@code @Transactional} 保护，可以回滚；
 *       Redis 向量库侧<b>没有事务</b>，删除/写入一旦执行就无法撤销。
 *       因此所有级联操作都把<b>向量操作放在第一步</b> ——
 *       万一后续数据库操作失败，留下的只是"检索不到但列表可见"的记录（可人工清理），
 *       而不会留下"库里查得到、界面删不掉"的孤儿向量。</li>
 *   <li><b>向量元数据契约</b>：写入向量时必须带上 {@code kb_id} / {@code doc_id} / {@code filename}
 *       三个元数据字段，删除时按 {@code kb_id}（删知识库）或 {@code doc_id + kb_id}（删文档）过滤。
 *       这三个字段必须在 {@code AiConfig#vectorStore} 中注册过，
 *       否则过滤表达式无法被解析（未注册的字段既不能过滤，也不会被回读）。</li>
 *   <li><b>ID 必须真实</b>：上传时先插数据库记录以拿到自增主键，再把该主键作为
 *       {@code doc_id} 写入向量元数据；顺序颠倒会导致向量元数据里的 doc_id 是 null，
 *       之后按 doc_id 删除将失效。</li>
 *   <li><b>同步处理</b>：上传是同步流程，耗时 = Tika 解析 + 分段 + N 次 Embedding 调用，
 *       没有异步任务与进度轮询接口，大文件会长时间占用请求线程。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：本类<b>不做权限校验</b>，任何能调用到它的人都能删除任意知识库；
 * 权限完全由 Controller 层的 {@code @PreAuthorize("hasRole('ADMIN')")} 保证，
 * 新增调用入口时必须自行补上鉴权。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements KnowledgeService {

    /** 知识库 MyBatis-Plus Mapper */
    private final KnowledgeBaseMapper kbMapper;
    /** 知识文档 MyBatis-Plus Mapper */
    private final KnowledgeDocumentMapper docMapper;
    /** RedisVectorStore——Spring AI 向量存储，内部自动完成 embedding + 存储 */
    private final VectorStore vectorStore;
    /**
     * TokenTextSplitter——文档分段处理器（chunkSize=500, overlap=100）
     * <p>
     * 由构造器注入（{@code AiConfig#textSplitter} 提供的 Bean），声明类型是接口
     * {@code DocumentTransformer}，因此本类不感知具体的分段策略实现。
     * <p>
     * 注意：注释中的"overlap=100"是历史描述 —— Spring AI 的 {@code TokenTextSplitter}
     * <b>并没有重叠（overlap）参数</b>，它按标点/换行等分隔符在 500 token 以内切分，
     * 相邻块之间不存在重叠文本。若业务上依赖"跨块上下文不丢失"，需要自行实现分段器。
     */
    private final DocumentTransformer textSplitter;

    /**
     * 创建知识库
     * <p>
     * 根据 DTO 创建知识库记录，默认状态为启用(1)，默认工作空间为平台级(0)。
     * <p>
     * 注意：本方法<b>不校验名称是否为空、也不做重名检查</b> ——
     * {@code name} 传 null 会照样插入成功，因此"名称必填"必须由上游保证。
     * <p>
     * 注意：新建的知识库在向量库中<b>不会创建任何东西</b>，索引是全局共享的，
     * 只有上传文档后才会产生带 {@code kb_id} 的向量。
     *
     * @param dto 知识库名称、描述、所属工作空间
     *            <p>
     *            不可为 null（会直接触发 NPE）；{@code workspaceId} 为 null 时兜底为 {@code 0L}，
     *            {@code name} / {@code description} 允许为 null。
     * @return 创建成功的知识库实体（包含自动生成的主键ID）
     *         <p>
     *         返回的是插入后的同一对象：主键已由数据库回填、{@code status} 已是 1、
     *         审计与时间字段由 {@code AuditMetaObjectHandler} 填充，
     *         调用方可以直接取 {@code getId()} 去上传文档。
     */
    @Override
    public KnowledgeBase create(KnowledgeBaseDTO dto) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setName(dto.getName());
        kb.setDescription(dto.getDescription());
        // workspaceId 为 null 时默认为0（平台级知识库）
        // 用三元表达式兜底，而不是依赖数据库默认值，保证返回对象里的字段与库中一致
        kb.setWorkspaceId(dto.getWorkspaceId() != null ? dto.getWorkspaceId() : 0L);
        kb.setStatus(1);  // 状态：正常
        // 插入后 MyBatis-Plus 会把自增主键回填到 kb 上，后续步骤依赖这一点
        kbMapper.insert(kb);
        log.info("知识库创建成功: id={}, name={}", kb.getId(), kb.getName());
        return kb;
    }

    /**
     * 按工作空间查询知识库列表
     * <p>
     * 仅返回状态正常(status=1)的知识库，按创建时间倒序排列。
     * <p>
     * 注意：查询由 MyBatis-Plus 自动附加逻辑删除条件（{@code deleted = 0}），
     * 因此被删除的知识库不会出现在结果中；但<b>停用（status=0）与删除是两回事</b>，
     * 停用只是被这里的条件过滤掉，记录仍可被恢复。
     *
     * @param workspaceId 工作空间ID，0 为平台级
     *                    <p>
     *                    取值范围：{@code 0} 或正整数；<b>不应为 null</b> ——
     *                    条件由等值拼接生成，传 null 会得到一个恒不成立的比较，结果为空列表。
     * @return 知识库列表
     *         <p>
     *         无数据时返回<b>空列表</b>而非 null；结果<b>未分页</b>，
     *         知识库数量增长后会一次性全部返回。
     */
    @Override
    public List<KnowledgeBase> listByWorkspace(Long workspaceId) {
        return kbMapper.selectList(
                new LambdaQueryWrapper<KnowledgeBase>()
                        .eq(KnowledgeBase::getWorkspaceId, workspaceId)
                        .eq(KnowledgeBase::getStatus, 1)  // 仅查询启用的知识库
                        // 最新创建的知识库排在最前，符合管理端"先看到刚建的"的使用习惯
                        .orderByDesc(KnowledgeBase::getCreateTime));
    }

    /**
     * 删除知识库（事务操作）
     * <p>
     * 三步级联删除：先删向量数据，再删文档记录，最后删知识库本身。
     * 使用 @Transactional 确保三步操作在同一个事务中完成。
     * <p>
     * <b>注意（事务覆盖不到向量库）</b>：{@code @Transactional} 只管得住 MySQL 的两步，
     * {@code vectorStore.delete(...)} 是对 Redis 的物理删除，<b>不受事务控制也不会回滚</b>。
     * 若第 2、3 步因数据库异常而回滚，向量已经被删掉且无法恢复 ——
     * 表现为"知识库还在、文档还在，但检索不到任何内容"。这是选择"先删向量"这一顺序的代价，
     * 相对于留下删不掉的孤儿向量，这里接受"记录残留"的不一致。
     * <p>
     * <b>注意（无存在性校验）</b>：不检查知识库是否存在，传入不存在的 ID 会静默成功。
     *
     * @param kbId 知识库ID
     *             <p>
     *             取值范围：正整数；不可为 null。
     *             该值会被直接拼进过滤表达式，由 MyBatis 与 RediSearch 各自解析；
     *             因为是 Long 类型，不存在表达式注入风险。
     * @throws RuntimeException 向量库不可用（Redis Stack 未启动 / 网络不通）时，
     *         {@code vectorStore.delete} 会抛出非法状态异常，
     *         此时数据库中的文档与知识库记录<b>都还在</b>，直接重试即可
     */
    @Override
    @Transactional
    public void delete(Long kbId) {
        // 步骤1：删除 Redis 向量库中该知识库的所有向量数据
        // kb_id 是注册过的 numeric 元数据字段，因此这里必须用数值比较（不能加引号）
        vectorStore.delete("kb_id == " + kbId);
        // 步骤2：删除 MySQL 中该知识库下的所有文档记录
        // 属于逻辑删除（deleted 置 1），记录仍留在表中，只是不再被查询命中
        docMapper.delete(new LambdaQueryWrapper<KnowledgeDocument>().eq(KnowledgeDocument::getKbId, kbId));
        // 步骤3：删除知识库记录本身
        kbMapper.deleteById(kbId);
        log.info("知识库删除成功: id={}", kbId);
    }

    /**
     * 上传文档并自动处理（事务操作）
     * <p>
     * 完整处理流程：
     * <ol>
     *   <li>验证知识库是否存在</li>
     *   <li>创建文档记录（状态：处理中）</li>
     *   <li>使用 Tika 解析文档全文</li>
     *   <li>使用 TokenTextSplitter 分段</li>
     *   <li>为每个分段添加元数据（kb_id/doc_id/filename）</li>
     *   <li>向量化并存储到 Redis VectorStore</li>
     *   <li>更新文档状态为已完成</li>
     * </ol>
     * <p>
     * 如果处理过程中出现 IO 异常，会将文档状态标记为失败(2)，并抛出业务异常。
     * <p>
     * <b>注意（为什么先插记录、再向量化）</b>：向量元数据里的 {@code doc_id} 必须是真实主键，
     * 而主键由数据库自增生成，所以只能"先插入 → 拿到回填的 id → 再写向量"。
     * 这也意味着：<b>向量库中不存在没有数据库记录的向量</b>是设计意图，
     * 但反过来不成立（记录可能因事务回滚而消失，向量却已经写进去了）。
     * <p>
     * <b>注意（失败分支的实际效果与直觉不同）</b>：
     * <ul>
     *   <li>这里只捕获 {@code IOException}，而它的实际来源仅有
     *       {@code file.getInputStream()}；Tika 的解析失败会被 {@code TikaDocumentReader}
     *       包装成 {@code RuntimeException}，<b>不会被这个分支捕获</b>，
     *       因此"文件损坏/格式不支持"时前端收到的是框架级错误，而不是"文档处理失败"这句提示。</li>
     *   <li>即便走进了本分支，{@code BusinessException} 也是运行时异常，
     *       而 {@code @Transactional} 默认只对运行时异常回滚 ——
     *       <b>前面写的 status=2 会连同 status=0 的插入一起被回滚</b>，
     *       库里通常看不到"失败(2)"的文档。把它当作"通知前端 + 不留脏数据"来看待更贴近实际。</li>
     *   <li>向量写入（{@code vectorStore.add}）不在数据库事务内：若向量化过程中途失败，
     *       已写入的部分向量不会回滚，而对应的文档记录会被回滚，
     *       于是可能留下 {@code doc_id} 指向已不存在记录的孤儿向量（只能手工清理）。</li>
     * </ul>
     * <p>
     * <b>注意（缺少前置校验）</b>：本方法不校验文件类型、不限制文件大小、不做内容去重，
     * 重复上传同一文件会产生多份向量；Tika 能识别的格式远超"PDF/Word/TXT"，
     * 实际等于"什么都收"，这一点在对外开放上传入口时需要重新评估。
     *
     * @param kbId 目标知识库ID
     *             <p>
     *             取值范围：正整数且必须已存在；为 null 或不存在时抛 {@code BusinessException}。
     * @param file 上传的文件（支持 PDF/Word/TXT/HTML 等格式）
     *             <p>
     *             不可为 null（否则调用 {@code getInputStream()} 时 NPE）；
     *             {@code getOriginalFilename()} 允许为 null，此时文件名会以 null 落库，
     *             并作为 {@code filename} 元数据写入向量（检索时引用来源会显示"未知文件"）。
     * @return 处理完成的文档实体
     *         <p>
     *         含回填的主键、解析后的全文、分段数与状态(1)；<b>失败时不会返回该对象</b>而是抛异常。
     * @throws BusinessException 知识库不存在，或读取上传流时发生 IO 异常
     * @throws RuntimeException Tika 解析失败、Embedding 接口调用失败、向量库不可用等
     *         由底层组件抛出的运行时异常，会原样冒泡（并触发事务回滚）
     */
    @Override
    @Transactional
    public KnowledgeDocument uploadDocument(Long kbId, MultipartFile file) {
        // 1. 验证知识库存在
        // 属于"先校验后写入"，不依赖数据库外键；因此并发删除知识库时理论上存在时间窗，
        // 但删除是逻辑删除，即使命中也只是产生了一条挂在已删除知识库下的文档
        KnowledgeBase kb = kbMapper.selectById(kbId);
        if (kb == null) throw new BusinessException("知识库不存在");

        // 2. 创建文档记录（状态：处理中）
        // 必须先落库：向量元数据需要真实的自增 doc_id，插入后 MyBatis-Plus 会把它回填到 doc 上
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setKbId(kbId);
        doc.setFilename(file.getOriginalFilename());
        doc.setStatus(0);  // 处理中
        docMapper.insert(doc);

        try {
            // 3. Tika 解析文档——支持 PDF/Word/TXT/HTML 等常见格式
            //    这里用流式包装而不是先落盘，避免临时文件管理；代价是解析完全在内存中进行
            TikaDocumentReader reader = new TikaDocumentReader(
                    new InputStreamResource(file.getInputStream()));
            List<Document> documents = reader.get();

            // 4. 智能分段——按语义边界切分为多段（chunkSize=500 tokens, overlap=100 tokens）
            //    apply 返回新列表，不会修改 documents；分段数量决定后续 Embedding 的调用次数
            List<Document> chunks = textSplitter.apply(documents);

            // 5. 为每个分段添加元数据——这些元数据将存入向量库，用于后续过滤检索
            //    这三个键必须与 AiConfig#vectorStore 中注册的元数据字段严格一致，
            //    改名字会导致过滤条件失效、引用来源显示不出文件名
            for (Document chunk : chunks) {
                chunk.getMetadata().put("kb_id", kbId);
                chunk.getMetadata().put("doc_id", doc.getId());
                chunk.getMetadata().put("filename", file.getOriginalFilename());
            }

            // 6. 向量化 + 存储——VectorStore 内部调用 EmbeddingModel 进行向量化，
            //    然后存入 Redis Stack 的向量索引中
            //    这一步是外部调用（付费 Embedding 接口），也是整个流程最慢、最容易失败的地方；
            //    它不在数据库事务内，失败时不会回滚已写入的向量
            vectorStore.add(chunks);

            // 7. 更新文档状态为已完成
            //    保存解析后的全文（仅留档，检索走向量库），并把分段数记录下来便于排查
            doc.setContent(documents.stream().map(Document::getText)
                    .collect(Collectors.joining("\n")));
            doc.setChunkCount(chunks.size());
            doc.setStatus(1);  // 已完成
            docMapper.updateById(doc);
            log.info("文档处理完成: kbId={}, docId={}, chunks={}", kbId, doc.getId(), chunks.size());
        } catch (IOException e) {
            // 处理失败：更新状态为失败(2)，抛出业务异常通知前端
            // 注意：仅覆盖读取上传流失败的场景；且随后的 BusinessException 属于运行时异常，
            // 会触发外层事务回滚，这两行更新通常不会真正落库（详见方法说明）
            doc.setStatus(2);
            docMapper.updateById(doc);
            throw new BusinessException("文档处理失败: " + e.getMessage());
        }
        return doc;
    }

    /**
     * 查询知识库下的文档列表
     * <p>
     * 返回指定知识库下的所有文档，按创建时间倒序排列。
     * <p>
     * 注意：不过滤处理状态（Processing/成功/失败都会返回），
     * 且会把大字段 {@code content} 一并查出并返回给前端 ——
     * 文档较多或单篇较大时响应体会明显膨胀，前端应避免在这个接口上做轮询。
     * <p>
     * 注意：不校验知识库是否存在，传入不存在的 ID 返回空列表而非报错。
     *
     * @param kbId 知识库ID
     *             <p>
     *             取值范围：正整数；不可为 null（等值条件传 null 会得到恒不成立的条件，结果为空）。
     * @return 文档列表（包含处理中和已完成的文档）
     *         <p>
     *         无数据时为<b>空列表</b>而非 null；结果未分页。
     */
    @Override
    public List<KnowledgeDocument> listDocuments(Long kbId) {
        return docMapper.selectList(
                new LambdaQueryWrapper<KnowledgeDocument>()
                        .eq(KnowledgeDocument::getKbId, kbId)
                        // 最近上传的排在最前，便于管理员确认刚上传的文档是否处理完成
                        .orderByDesc(KnowledgeDocument::getCreateTime));
    }

    /**
     * 删除文档
     * <p>
     * 先删除 Redis 向量库中该文档的所有向量数据（按 doc_id + kb_id 精确过滤），
     * 再删除 MySQL 中的文档记录。
     * <p>
     * <b>注意（本方法没有 {@code @Transactional}）</b>：与 {@link #delete(Long)} 不同，
     * 这里两步操作不在同一事务中。若向量已删而数据库删除失败，
     * 记录会停留在"列表可见、检索不到"的状态；反之若记录已删而向量残留，
     * 则会产生被检索到但界面上无法管理的孤儿片段。因为向量删除无法回滚，
     * 这个窗口只能靠"先删向量"的顺序把影响面压到最小。
     * <p>
     * <b>注意（无存在性校验的副作用）</b>：文档不存在时不会删除任何向量，
     * 但同样不会报错，调用方无法判断"真的删了"还是"本来就没有"。
     *
     * @param docId 文档ID
     *              <p>
     *              取值范围：正整数；不可为 null。该值会先用于查记录取 {@code kbId}，
     *              再拼接进向量过滤表达式；因为是 Long 类型，不存在表达式注入风险。
     * @throws RuntimeException 向量库不可用时由 {@code vectorStore.delete} 抛出，
     *         此时数据库记录尚未删除，可直接重试
     */
    @Override
    public void deleteDocument(Long docId) {
        // 先查出记录，目的有两个：判断文档是否存在，以及拿到 kbId 用于构造过滤条件
        KnowledgeDocument doc = docMapper.selectById(docId);
        if (doc != null) {
            // 从向量库中删除该文档的所有向量（使用 doc_id 和 kb_id 双重过滤确保精确匹配）
            // 双重条件既是"精确匹配"也是防御：即使 doc_id 在自增序列中被误用，
            // 加上 kb_id 也能避免跨知识库误删
            vectorStore.delete("doc_id == " + docId + " && kb_id == " + doc.getKbId());
        }
        // 逻辑删除数据库记录：MyBatis-Plus 会转换为 UPDATE ... SET deleted = 1
        docMapper.deleteById(docId);
        log.info("文档删除: docId={}", docId);
    }
}
