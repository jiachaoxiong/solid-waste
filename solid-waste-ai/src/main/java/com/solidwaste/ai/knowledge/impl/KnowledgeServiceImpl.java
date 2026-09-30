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
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 知识库管理服务实现 —— 基于 Spring AI VectorStore + TikaDocumentReader
 * <p>
 * 提供知识库的完整生命周期管理，以及文档上传、向量重建的全流程：
 * <ol>
 *   <li><b>文档解析</b>：使用 Apache Tika 解析 PDF/Word/TXT/HTML 等多种格式</li>
 *   <li><b>智能分段</b>：使用 TokenTextSplitter 按语义边界切分文本</li>
 *   <li><b>向量化</b>：通过通义千问 Embedding 模型将文本转为向量</li>
 *   <li><b>写入并回读验证</b>：存入 Redis VectorStore 后<b>立刻按 doc_id 回查一次</b>，
 *       确认向量真的可被检索（见 {@link #indexDocument}）</li>
 * </ol>
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>两个存储、两套事务语义</b>：MySQL 侧可以回滚，Redis 向量库侧<b>没有事务</b>，
 *       删除/写入一旦执行就无法撤销；因此所有级联操作都把向量操作放在第一步。</li>
 *   <li><b>向量元数据契约</b>：写入向量时必须带上 {@code kb_id} / {@code doc_id} / {@code filename}
 *       三个元数据字段，删除与回读验证都按它们过滤。这三个字段必须在
 *       {@code AiConfig#vectorStore} 中注册过，否则过滤表达式无法被解析。</li>
 *   <li><b>ID 必须真实</b>：上传时先插数据库记录以拿到自增主键，再把该主键作为
 *       {@code doc_id} 写入向量元数据；顺序颠倒会导致向量元数据里的 doc_id 是 null。</li>
 *   <li><b>状态必须可信</b>：{@code status=1}（已完成）<b>只在回读验证通过后才写入</b>。
 *       2026-09-26 实测事故：MySQL 中 9 篇文档全部显示"已完成、共 13 个分块"，
 *       而向量库里只剩 1 个向量 key —— 界面与事实完全背离，且没有任何提示。
 *       现在"写入成功"由回读验证背书，验证不过则记为 {@link #STATUS_VECTOR_MISSING}。</li>
 *   <li><b>上传流程刻意不加 {@code @Transactional}</b>：向量写入不在数据库事务内，
 *       而失败状态（解析失败/向量未生效）恰恰是管理员唯一能看到的线索。
 *       若整个方法包在事务里，抛出业务异常会把状态更新一起回滚，
 *       结果是"库里什么都没有、界面上也看不出失败原因"（这是修复前的真实行为）。</li>
 *   <li><b>同步处理</b>：上传是同步流程，耗时 = Tika 解析 + 分段 + N 次 Embedding 调用
 *       + 1 次回读验证，没有异步任务与进度轮询接口，大文件会长时间占用请求线程。
 *       前端该接口的 15s 超时对稍大的文档并不够用（属于已知限制）。</li>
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

    /** 处理中：记录已插入，解析/向量化尚未完成 */
    private static final int STATUS_PROCESSING = 0;
    /** 已完成：解析、向量写入、回读验证全部通过 */
    private static final int STATUS_DONE = 1;
    /** 失败：文件读取或解析失败，未产生向量 */
    private static final int STATUS_FAILED = 2;
    /**
     * 向量未生效：文本已解析入库，但向量写入后<b>回读不到</b>（或回读本身失败）
     * <p>
     * 这个状态是本次修复新增的。它专门用来暴露"数据库说成功、向量库其实没有"这一类
     * 不一致 —— 该状态既可能出现在上传时，也可能出现在重建（{@link #rebuildVectors}）时；
     * 管理端看到它应当直接点"重建向量"，而不是重新上传文件。
     */
    private static final int STATUS_VECTOR_MISSING = 3;

    /**
     * 允许上传的文件扩展名（小写，不含点）
     * <p>
     * 前端上传框的 {@code accept} 只是浏览器侧的建议，可被绕过，因此服务端必须再校验一次。
     * 刻意<b>不做内容嗅探式白名单</b>：Tika 能识别的格式远多于本列表，
     * 若按"Tika 能解析"来放行，等于把这份列表的意义取消掉。
     * <p>
     * 注意：判定依据是<b>扩展名</b>而非 Content-Type —— 后者由客户端提供，不可信。
     */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "doc", "docx", "txt");

    /**
     * 文件名最大长度，与 {@code t_knowledge_document.filename} 列宽（varchar(255)）一致
     * <p>
     * 超长会在数据库层被截断或直接报错，导致"上传成功但文件名看不到"，
     * 因此在进入数据库之前先自行截断。
     */
    private static final int MAX_FILENAME_LENGTH = 255;

    /** 知识库 MyBatis-Plus Mapper */
    private final KnowledgeBaseMapper kbMapper;
    /** 知识文档 MyBatis-Plus Mapper */
    private final KnowledgeDocumentMapper docMapper;
    /** RedisVectorStore——Spring AI 向量存储，内部自动完成 embedding + 存储 */
    private final VectorStore vectorStore;
    /**
     * TokenTextSplitter——文档分段处理器
     * <p>
     * 由构造器注入（{@code AiConfig#textSplitter} 提供的 Bean），声明类型是接口
     * {@code DocumentTransformer}，因此本类不感知具体的分段策略实现。
     * <p>
     * 注意：Spring AI 的 {@code TokenTextSplitter} <b>并没有重叠（overlap）参数</b>，
     * 它按标点/换行等分隔符在目标块大小以内切分，相邻块之间不存在重叠文本。
     * 若业务上依赖"跨块上下文不丢失"，需要自行实现分段器。
     */
    private final DocumentTransformer textSplitter;

    /**
     * 创建知识库
     * <p>
     * 根据 DTO 创建知识库记录，默认状态为启用(1)，默认工作空间为平台级(0)。
     * <p>
     * 注意：本方法<b>不校验名称是否为空、也不做重名检查</b> ——
     * 实测数据库中曾同时存在两个同名"固废分类知识库"，
     * 因此"名称必填/不重名"必须由上游保证（当前前端只在按钮上做了非空禁用）。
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
     * 表现为"知识库还在、文档还在，但检索不到任何内容"。此时可按知识库执行
     * {@link #rebuildVectors(Long)} 从数据库中的 {@code content} 重建向量。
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
     * 上传文档并自动处理
     * <p>
     * 完整处理流程：
     * <ol>
     *   <li>校验知识库存在、文件非空且扩展名受支持</li>
     *   <li>创建文档记录（状态：处理中 0）</li>
     *   <li>使用 Tika 解析文档全文</li>
     *   <li>使用 TokenTextSplitter 分段</li>
     *   <li>为每个分段添加元数据（kb_id/doc_id/filename）并写入向量库</li>
     *   <li><b>回读验证</b>：按 doc_id 检索一次，确认向量真的可被检索到</li>
     *   <li>更新文档状态为已完成(1)；验证不过则记为向量未生效(3) 并抛异常</li>
     * </ol>
     * <p>
     * <b>注意（为什么先插记录、再向量化）</b>：向量元数据里的 {@code doc_id} 必须是真实主键，
     * 而主键由数据库自增生成，所以只能"先插入 → 拿到回填的 id → 再写向量"。
     * <p>
     * <b>注意（本方法没有 {@code @Transactional}，这是刻意的）</b>：
     * 失败状态是管理员唯一的排查线索，而向量写入本来就不受数据库事务管辖。
     * 若加上事务，抛出业务异常会把"失败/向量未生效"的状态更新一起回滚 ——
     * 修复前就是这样，导致库里既看不到失败记录、界面也只显示一句通用错误。
     * <p>
     * <b>注意（文件大小上限不在此处校验）</b>：上限由
     * {@code spring.servlet.multipart.max-file-size}（当前 20MB）在进入本方法之前拦截，
     * 超限由 {@code GlobalExceptionHandler} 返回 413 与真实上限；
     * 这里只校验"非空 + 扩展名"，避免同一个数字在两处维护。
     *
     * <b>注意（失败原因会持久化）</b>：解析失败记为 2、向量未生效记为 3，
     * 两者都会写库后再抛异常，因此管理端在文档列表里能看到失败原因。
     *
     * @param kbId 目标知识库ID
     *             <p>
     *             取值范围：正整数且必须已存在；为 null 或不存在时抛 {@code BusinessException}。
     * @param file 上传的文件（支持 pdf/doc/docx/txt）
     *             <p>
     *             不可为 null 且不可为空文件；扩展名不在白名单内时抛 {@code BusinessException}。
     *             {@code getOriginalFilename()} 允许为 null，此时文件名记为"未命名文档"。
     * @return 处理完成的文档实体
     *         <p>
     *         含回填的主键、解析后的全文、分段数与状态(1)；<b>失败时不会返回该对象</b>而是抛异常，
     *         但失败原因会以状态(2 解析失败 / 3 向量未生效)留在数据库中供管理端查看。
     * @throws BusinessException 知识库不存在、文件为空、扩展名不受支持、读取失败或解析失败
     * @throws RuntimeException Embedding 接口调用失败、向量库不可用等底层异常
     */
    @Override
    public KnowledgeDocument uploadDocument(Long kbId, MultipartFile file) {
        // 1. 验证知识库存在
        // 属于"先校验后写入"，不依赖数据库外键；因此并发删除知识库时理论上存在时间窗，
        // 但删除是逻辑删除，即使命中也只是产生了一条挂在已删除知识库下的文档
        KnowledgeBase kb = kbMapper.selectById(kbId);
        if (kb == null) throw new BusinessException("知识库不存在");
        // 2. 校验文件本身（非空 + 扩展名白名单），不通过时不产生任何记录
        String filename = validateAndResolveFilename(file);

        // 3. 创建文档记录（状态：处理中）
        // 必须先落库：向量元数据需要真实的自增 doc_id，插入后 MyBatis-Plus 会把它回填到 doc 上
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setKbId(kbId);
        doc.setFilename(filename);
        doc.setStatus(STATUS_PROCESSING);
        docMapper.insert(doc);

        // 4. Tika 解析文档——支持 PDF/Word/TXT/HTML 等常见格式
        //    用流式包装而不是先落盘，避免临时文件管理；代价是解析完全在内存中进行
        String fullText;
        try {
            TikaDocumentReader reader = new TikaDocumentReader(
                    new InputStreamResource(file.getInputStream()));
            fullText = reader.get().stream()
                    .map(Document::getText)
                    .collect(Collectors.joining("\n"));
        } catch (IOException e) {
            // 读取上传流失败（客户端中断、临时文件丢失等）
            markFailed(doc);
            throw new BusinessException("文档读取失败: " + e.getMessage());
        } catch (RuntimeException e) {
            // Tika 对损坏/加密/不支持的文件抛的是运行时异常，而不是 IOException。
            // 修复前这类异常会直接冒泡成 500，且事务回滚后连"失败"状态都留不下，
            // 管理员只能看到"服务器内部错误"，完全不知道是文件本身的问题。
            markFailed(doc);
            log.warn("文档解析失败: kbId={}, docId={}, filename={}", kbId, doc.getId(), filename, e);
            throw new BusinessException("文档解析失败，请确认文件未损坏且格式受支持");
        }

        // 5. 分段 + 打元数据 + 写入向量库 + 回读验证
        try {
            int chunkCount = indexDocument(kbId, doc.getId(), filename, fullText);
            doc.setContent(fullText);
            doc.setChunkCount(chunkCount);
            doc.setStatus(STATUS_DONE);  // 已完成（已通过回读验证）
            docMapper.updateById(doc);
            log.info("文档处理完成: kbId={}, docId={}, chunks={}", kbId, doc.getId(), chunkCount);
        } catch (RuntimeException e) {
            // 向量写入链路上的<b>任何</b>失败都归到"向量未生效"：
            //   · BusinessException —— 回读验证没查到（文本在、向量没生效）
            //   · 其他运行时异常 —— 分段器异常、Embedding 接口失败、Redis 不可达
            // 必须显式落库的原因：修复前这里只更新状态、然后被事务回滚，
            // 记录会永久停在"处理中(0)"，界面上既看不到失败也没有线索。
            doc.setContent(fullText);
            doc.setStatus(STATUS_VECTOR_MISSING);
            docMapper.updateById(doc);
            log.error("文档向量未生效: kbId={}, docId={}, filename={}", kbId, doc.getId(), filename, e);
            throw e;
        }
        return doc;
    }

    /**
     * 重建指定知识库下全部文档的向量（{@link #STATUS_VECTOR_MISSING} 的补救入口）
     * <p>
     * 使用场景：向量库被清空/重启丢失/索引被重建后，MySQL 中的文档记录与
     * {@code content} 全文都还在，但检索不到任何内容（实测事故现场）。
     * 本方法按文档逐篇重放"分段 → 打元数据 → 写入 → 回读验证"，因此
     * <b>不需要重新上传文件</b>，也不依赖原始文件。
     * <p>
     * <b>幂等性</b>：每篇文档在写入前先按 {@code doc_id + kb_id} 删除旧向量，
     * 因此重复执行不会产生重复向量（重复向量会让同一内容在检索里被重复召回）。
     * <p>
     * <b>成本</b>：每次调用都会对全部文档重新调用 Embedding 接口（付费），
     * 每篇文档 = 分段数 + 1（回读验证）次向量化。文档很多时请勿频繁调用。
     * <p>
     * <b>注意（逐篇容错）</b>：单篇失败不会中断整体，失败的那篇记为
     * {@link #STATUS_VECTOR_MISSING}，成功的那篇记为 {@link #STATUS_DONE}，
     * 因此返回值（成功篇数）与文档列表里的状态共同构成执行报告。
     * <p>
     * <b>注意（无 {@code content} 的文档会被跳过）</b>：早期记录可能没有留存全文，
     * 这类文档无法重建，只能重新上传（会计入日志的 skipped 数与返回值之外）。
     *
     * @param kbId 知识库ID
     *             <p>
     *             取值范围：正整数且必须已存在，否则抛 {@code BusinessException}。
     * @return 成功重建并已通过回读验证的文档篇数
     *         <p>
     *         取值范围 {@code 0..n}；返回 0 不代表失败 —— 知识库本来就没有文档，
     *         或所有文档都没有留存全文时都是 0。
     * @throws BusinessException 知识库不存在时抛出（在开始重建之前，不会产生副作用）
     */
    @Override
    public int rebuildVectors(Long kbId) {
        if (kbMapper.selectById(kbId) == null) {
            throw new BusinessException("知识库不存在");
        }
        // 按 id 升序（近似上传顺序）逐篇重建，便于日志对照
        List<KnowledgeDocument> docs = docMapper.selectList(
                new LambdaQueryWrapper<KnowledgeDocument>()
                        .eq(KnowledgeDocument::getKbId, kbId)
                        .orderByAsc(KnowledgeDocument::getId));

        int rebuilt = 0;
        int skipped = 0;
        int failed = 0;
        for (KnowledgeDocument doc : docs) {
            String text = doc.getContent();
            if (text == null || text.isBlank()) {
                // 没有留存全文就无法重建；不改状态，避免把"无法重建"误标成"向量未生效"
                skipped++;
                log.warn("跳过无全文的文档，无法重建向量: docId={}, filename={}", doc.getId(), doc.getFilename());
                continue;
            }
            try {
                // 幂等前提：先清掉该文档的旧向量，避免重复上传/重复重建产生重复召回
                vectorStore.delete("doc_id == " + doc.getId() + " && kb_id == " + kbId);
                int chunkCount = indexDocument(kbId, doc.getId(), doc.getFilename(), text);
                doc.setChunkCount(chunkCount);
                doc.setStatus(STATUS_DONE);
                docMapper.updateById(doc);
                rebuilt++;
            } catch (RuntimeException e) {
                doc.setStatus(STATUS_VECTOR_MISSING);
                docMapper.updateById(doc);
                failed++;
                log.warn("文档向量重建失败: docId={}, filename={}", doc.getId(), doc.getFilename(), e);
            }
        }
        log.info("知识库向量重建完成: kbId={}, 成功={}, 跳过(无全文)={}, 失败={}", kbId, rebuilt, skipped, failed);
        return rebuilt;
    }

    /**
     * 查询知识库下的文档列表
     * <p>
     * 返回指定知识库下的所有文档，按创建时间倒序排列。
     * <p>
     * 注意：不过滤处理状态（处理中/已完成/失败/向量未生效都会返回），
     * 且会把大字段 {@code content} 一并查出并返回给前端 ——
     * 文档较多或单篇较大时响应体会明显膨胀，前端应避免在这个接口上做轮询。
     * <p>
     * 注意：不校验知识库是否存在，传入不存在的 ID 返回空列表而非报错。
     *
     * @param kbId 知识库ID
     *             <p>
     *             取值范围：正整数；不可为 null（等值条件传 null 会得到恒不成立的条件，结果为空）。
     * @return 文档列表（包含各处理状态的文档）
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

    // ==================== 内部方法 ====================

    /**
     * 校验上传文件并返回清洗后的文件名
     * <p>
     * 校验三件事：文件非空、扩展名在白名单内、文件名可清洗出非空结果。
     * 全部通过后返回可直接落库的短文件名。
     * <p>
     * <b>为什么按扩展名而不是 Content-Type</b>：Content-Type 由客户端提供，可任意伪造；
     * 扩展名同样可伪造，但至少与"用户看到的文件"一致，且本方法不把它当作安全边界，
     * 真正的边界是"Tika 只解析、不执行"以及向量库只存文本。
     *
     * @param file 上传文件，可为 null
     * @return 清洗后的文件名（去目录、截断到列宽、空名兜底为"未命名文档"）
     * @throws BusinessException 文件为 null/空、扩展名不受支持时抛出
     */
    private String validateAndResolveFilename(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        String rawName = file.getOriginalFilename();
        String extension = extensionOf(rawName);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            // 提示里带上允许的类型，避免用户反复试错；不回显用户传入的扩展名，防止构造回显内容
            throw new BusinessException("仅支持 PDF、Word(doc/docx)、TXT 格式的文件");
        }
        return sanitizeFilename(rawName);
    }

    /**
     * 取文件扩展名（小写，不含点）
     *
     * @param filename 原始文件名，可为 null
     * @return 小写扩展名；无扩展名或文件名为 null 时返回空串（调用方据此判定不在白名单）
     */
    private String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        // 点在最后一位（"abc."）或不存在时视为无扩展名
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        // 用 Locale.ROOT 避免土耳其语等区域把 I 转成无点 i 造成大小写判断异常
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 清洗文件名，使其可安全落库与作为向量 tag 元数据
     * <p>
     * 处理三件事：
     * <ol>
     *   <li><b>去掉目录部分</b>：某些客户端会把完整路径塞进 originalFilename
     *       （如 {@code C:\tmp\a.pdf} 或 {@code ../../etc/passwd}）。
     *       本项目的文件名不参与文件系统拼接，因此不存在路径穿越；
     *       但保留路径会让 {@code filename} 这个 Redis <b>tag</b> 字段带上
     *       {@code \} {@code /} 等特殊字符，将来一旦按文件名过滤就会拼出非法查询。</li>
     *   <li><b>截断到列宽</b>：超长会在数据库层被截断或报错。</li>
     *   <li><b>空值兜底</b>：清洗后为空时给一个可读的默认名，避免引用来源显示空白。</li>
     * </ol>
     *
     * @param rawName 原始文件名，可为 null
     * @return 清洗后的文件名，恒为非 null 非空白
     */
    private String sanitizeFilename(String rawName) {
        if (rawName == null) {
            return "未命名文档";
        }
        // 同时兼容 Windows 与 Unix 分隔符：不能用 Paths.get()，它在 Windows 上不把 '/' 当分隔符
        String name = rawName;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.trim();
        if (name.isEmpty()) {
            return "未命名文档";
        }
        if (name.length() > MAX_FILENAME_LENGTH) {
            name = name.substring(0, MAX_FILENAME_LENGTH);
        }
        return name;
    }

    /**
     * 把文本切分、打元数据、写入向量库，并<b>回读验证</b>是否真的可检索
     * <p>
     * <b>为什么 add() 成功还不够</b>：{@code vectorStore.add()} 只保证"数据写进了 Redis"，
     * 不保证"索引认了这条数据"。索引 schema 与元数据字段不匹配、索引名被改、
     * 索引被删除等情况都会让 add 静默成功而检索永远为空 ——
     * 这正是"数据库显示 9 篇已完成、向量库实际只剩 1 条"能被长期掩盖的原因。
     * 因此这里用<b>同一个 doc_id 做一次过滤检索</b>来验证：查不到就说明索引没生效。
     * <p>
     * 验证成本：额外 1 次 Embedding 调用（用第一个分块自身文本作为查询），
     * 相对于"向量静默丢失"的后果，这个代价是值得的。
     *
     * @param kbId     知识库ID，写入向量元数据
     * @param docId    文档ID（真实主键），写入向量元数据并作为回读过滤条件
     * @param filename 文件名，写入向量元数据（tag 字段）
     * @param text     文档全文，由调用方保证非 null
     * @return 写入的片段数（{@code chunks.size()}）
     * @throws BusinessException 回读验证未通过（写入的向量检索不到）时抛出
     */
    private int indexDocument(Long kbId, Long docId, String filename, String text) {
        // 防御：doc_id 必须是真实主键。它为 null 时拼出的过滤表达式是 "doc_id == null"，
        // 会在 Spring AI 的表达式解析器里抛出难以定位的 ANTLR 语法错误
        // （实测：FilterExpressionParseException "no viable alternative at input 'null'"）。
        // 这类错误看起来像"过滤语法写错了"，实际原因是主键没回填 —— 提前挡住，直指病因。
        if (docId == null) {
            throw new IllegalStateException("文档主键为空，无法写入向量元数据（插入后应回填自增主键）");
        }
        // 分段：apply 返回新列表，不会修改入参文档；分段数量决定后续 Embedding 的调用次数
        List<Document> chunks = textSplitter.apply(List.of(new Document(text)));

        // 这三个键必须与 AiConfig#vectorStore 中注册的元数据字段严格一致，
        // 改名字会导致过滤条件失效、引用来源显示不出文件名
        for (Document chunk : chunks) {
            chunk.getMetadata().put("kb_id", kbId);
            chunk.getMetadata().put("doc_id", docId);
            chunk.getMetadata().put("filename", filename);
        }

        // 向量化 + 存储（外部付费调用，也是整个流程最慢、最容易失败的地方）
        vectorStore.add(chunks);

        if (chunks.isEmpty()) {
            // 极端情况：解析出的文本被分段器判定为无有效内容。
            // 此时没有可检索的片段，等同于"没写进去"，必须报错而不是记成功。
            throw new BusinessException("文档内容为空或无法切分出有效片段，未产生可检索的向量");
        }

        // 回读验证：用第一个分块的文本去查自己，过滤条件锁定本次写入的 doc_id。
        // similarityThreshold(0.0) = 接受全部，只要索引里有这条就一定能查回来
        List<Document> probe = vectorStore.similaritySearch(SearchRequest.builder()
                .query(chunks.get(0).getText())
                .topK(1)
                .similarityThreshold(0.0)
                .filterExpression("doc_id == " + docId)
                .build());
        if (probe == null || probe.isEmpty()) {
            throw new BusinessException("文档已解析，但写入的向量检索不到（索引未生效），请点击「重建向量」重试");
        }
        return chunks.size();
    }

    /**
     * 把文档标记为解析失败（status=2）并落库
     * <p>
     * 单独抽出来的原因是：本流程刻意不加事务，状态更新必须显式执行且要保证
     * 在抛异常之前完成 —— 否则管理员在界面上看不到任何失败原因。
     *
     * @param doc 已插入的文档记录（含主键），不可为 null
     */
    private void markFailed(KnowledgeDocument doc) {
        doc.setStatus(STATUS_FAILED);
        docMapper.updateById(doc);
    }
}
