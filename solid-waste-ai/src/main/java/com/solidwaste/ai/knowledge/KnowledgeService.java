package com.solidwaste.ai.knowledge;

import com.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.solidwaste.ai.entity.KnowledgeBase;
import com.solidwaste.ai.entity.KnowledgeDocument;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 知识库管理服务 —— 知识库 CRUD + 文档上传/处理
 * <p>
 * <b>职责</b>：维护「知识库 → 文档 → 向量」三级数据的生命周期，
 * 是 RAG 检索侧的数据供给入口。所有方法仅供管理员接口调用。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>双存储一致性由本层负责</b>：元数据在 MySQL（{@code t_knowledge_base} /
 *       {@code t_knowledge_document}），检索数据在 Redis Stack 向量库。
 *       数据库操作有事务、向量库操作<b>没有事务</b>，因此删除顺序被刻意设计为
 *       「先删向量、再删记录」—— 宁可留下无用的记录，也不留下检索得到的孤儿向量。</li>
 *   <li><b>向量元数据契约</b>：上传时必须为每个文本块写入 {@code kb_id} / {@code doc_id} /
 *       {@code filename} 三个元数据字段，删除时依赖 {@code kb_id} / {@code doc_id} 过滤。
 *       这三个字段的注册与类型定义在 {@code com.solidwaste.ai.config.AiConfig#vectorStore}，
 *       <b>改动其一必须同步改动另一处</b>。</li>
 *   <li><b>失败语义</b>：知识库不存在、文档处理失败时抛
 *       {@code com.solidwaste.common.BusinessException}（运行时异常 → HTTP 200 + 业务错误码），
 *       而不是返回 null，调用方无需做返回值判空。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：删除类方法<b>不做归属与权限校验</b>，
 * 管理员可以删除任意工作空间下的知识库；权限完全依赖接口层的
 * {@code @PreAuthorize("hasRole('ADMIN')")}。
 */
public interface KnowledgeService {

    /**
     * 创建知识库
     * <p>
     * 只写入元数据记录，不涉及向量库；新建的知识库是空的，需要再上传文档才会产生可检索的向量。
     *
     * @param dto 知识库名称、描述、所属工作空间
     *            <p>
     *            不可为 null；{@code name} 语义上必填但<b>无校验注解</b>，传 null 同样能创建成功；
     *            {@code workspaceId} 为 null 时由实现兜底为 {@code 0}（平台级）。
     * @return 创建成功的知识库实体（包含自动生成的主键ID）
     *         <p>
     *         返回的就是落库后的对象（主键已回填、{@code status} 已置 1、{@code workspaceId} 已兜底），
     *         调用方可直接取 {@code getId()} 继续上传文档，无需再查一次库。
     */
    KnowledgeBase create(KnowledgeBaseDTO dto);

    /**
     * 知识库列表（按工作空间）
     * <p>
     * 只返回状态正常的记录，已停用（{@code status = 0}）与已逻辑删除的知识库都不会出现。
     *
     * @param workspaceId 工作空间ID，0 为平台级
     *                    <p>
     *                    取值范围：{@code 0} 或正整数；<b>不允许为 null</b> ——
     *                    实现会把它直接作为等值条件拼接，传 null 会生成
     *                    {@code workspace_id = null} 这类恒不成立的条件，查询结果为空。
     * @return 知识库列表（按创建时间倒序）
     *         <p>
     *         无匹配数据时返回<b>空列表</b>而非 null；结果未分页，数据量大时需在上层补分页。
     */
    List<KnowledgeBase> listByWorkspace(Long workspaceId);

    /**
     * 删除知识库（同时删除关联向量）
     * <p>
     * 级联删除：向量数据（按 {@code kb_id} 过滤）→ 文档记录 → 知识库记录。
     * <p>
     * 注意：本方法<b>不校验知识库是否存在</b>，传入不存在的 ID 会静默成功（各步骤影响 0 行/0 条），
     * 调用方无法据此判断删除是否真的发生了。
     *
     * @param kbId 知识库ID
     *             <p>
     *             取值范围：正整数；不可为 null（为 null 时会拼出非法的过滤表达式）。
     * @throws RuntimeException 向量库不可用时（如 Redis 连接失败）会直接抛出，
     *         此时数据库中的记录尚未删除，需要重试；详见实现类的说明。
     */
    void delete(Long kbId);

    /**
     * 上传文档并处理（解析→分段→向量化→存储）
     * <p>
     * 同步完成全部处理步骤，接口耗时取决于文件大小与 Embedding 接口速度，
     * 大文件可能触发网关超时（本方法没有异步化与进度查询能力）。
     *
     * @param kbId 目标知识库ID
     *             <p>
     *             取值范围：正整数，且必须已存在；不存在时抛 {@code BusinessException}。
     * @param file 上传的文件（支持 PDF/Word/TXT/HTML 等格式）
     *             <p>
     *             不可为 null；格式由 Apache Tika 自行嗅探，<b>不做扩展名白名单与大小限制</b>，
     *             上传与处理受限于容器内存与请求体上限。
     * @return 处理完成的文档实体
     *         <p>
     *         含回填的主键、解析文本、分段数与状态；<b>处理失败时不会返回该对象</b>而是抛异常。
     * @throws BusinessException 当知识库不存在或文档处理失败时抛出
     *         <p>
     *         处理失败分支会先把状态记为失败(2)，但因为随后抛出的是运行时异常，
     *         外层事务会整体回滚，<b>该状态往往不会被真正持久化</b>，
     *         前端看到的是一条错误提示而不是"失败状态的文档"，排查时不要依赖列表里的失败记录。
     */
    KnowledgeDocument uploadDocument(Long kbId, MultipartFile file);

    /**
     * 知识库下的文档列表
     * <p>
     * 返回全部状态的文档（处理中/已完成/失败），并会把解析后的完整文本一并查出。
     *
     * @param kbId 知识库ID
     *             <p>
     *             取值范围：正整数；不可为 null。不校验知识库是否存在，
     *             传入不存在的 ID 返回空列表。
     * @return 文档列表（按创建时间倒序）
     *         <p>
     *         无数据时为<b>空列表</b>而非 null；未分页，且包含大字段 {@code content}，
     *         文档较多时响应体可能很大。
     */
    List<KnowledgeDocument> listDocuments(Long kbId);

    /**
     * 删除文档
     * <p>
     * 先按 {@code doc_id} + {@code kb_id} 精确删除向量库中的片段，再删除数据库记录。
     * <p>
     * 注意：本方法<b>未加 {@code @Transactional}</b> —— 向量删除成功而数据库删除失败时，
     * 记录会残留为「列表可见但检索不到」的状态，属于已知的不一致窗口。
     *
     * @param docId 文档ID
     *              <p>
     *              取值范围：正整数；不可为 null。文档不存在时<b>静默成功</b>（不抛异常），
     *              调用方拿不到"删了个不存在的东西"的反馈。
     */
    void deleteDocument(Long docId);
}
