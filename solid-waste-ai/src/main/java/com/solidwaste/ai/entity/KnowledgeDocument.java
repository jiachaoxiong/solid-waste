package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识文档实体 —— 上传到知识库的单个文档及其处理状态
 * <p>
 * 每个文档上传后经过 Tika 解析（支持 PDF/Word/TXT 等格式）、
 * TokenTextSplitter 分段、以及通义千问 Embedding 向量化，
 * 最终存入 Redis VectorStore 供 RAG 检索使用。
 * 文档的生命周期：上传 → 处理中(0) → 已完成(1) 或 失败(2) 或 向量未生效(3)。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>三段式落库</b>：本表存的是「文档元数据 + 解析后的纯文本」，而真正被检索的是
 *       切分后写入向量库的片段。三者通过向量元数据中的 {@code kb_id} / {@code doc_id} /
 *       {@code filename} 关联，因此<b>元数据必须与 {@code doc.getId()} 一致</b>，
 *       否则删除文档时按 {@code doc_id} 过滤会删不掉向量。</li>
 *   <li><b>status 字段语义</b>：0 处理中、1 已完成、2 失败（解析失败）、3 向量未生效
 *       （文本已入库但向量回读不到）。列表接口不过滤状态，四种状态的记录都会返回给管理端；
 *       {@code chunkCount} 仅在成功时被赋值，失败或处理中的记录该字段为 null。
 *       状态 3 是 2026-09-26 修复"数据库说成功、向量库其实没有"这一不一致时新增的，
 *       它对应的补救动作是<b>重建向量</b>（重新上传是不必要的）。</li>
 *   <li><b>content 是冗余存储</b>：完整的解析文本会整篇写入本字段（数据库列应为大文本类型），
 *       文档列表接口会把 content 一起查出来返回，文档较大时响应体可能显著膨胀。</li>
 *   <li><b>逻辑删除</b>：继承 {@link BaseEntity}，删除为逻辑删除；但对应的向量是<b>物理删除</b>，
 *       两者语义不一致，删除后无法通过恢复数据库记录来找回向量。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：失败态（2 / 3）会<b>真实持久化</b>在库中 —— 上传流程刻意不加事务，
 * 就是为了让失败原因在管理端可见；详见
 * {@code com.solidwaste.ai.knowledge.impl.KnowledgeServiceImpl#uploadDocument}。
 *
 * @see com.solidwaste.ai.entity.KnowledgeBase 所属的知识库实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_knowledge_document")
public class KnowledgeDocument extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /**
     * 关联知识库ID（外键，关联 t_knowledge_base 表）
     * <p>
     * 上传时必须指向一个已存在的知识库，服务层会先查库校验；
     * 该值同时被写入向量元数据的 {@code kb_id} 字段，是「按知识库限定检索范围」的依据。
     */
    private Long kbId;

    /**
     * 原始文件名（保留用户上传时的原始文件名，仅做必要的清洗）
     * <p>
     * 取值经过 {@code KnowledgeServiceImpl#sanitizeFilename}：去掉目录部分、截断到列宽、
     * 空值兜底为"未命名文档"。清洗的理由有两点：一是某些客户端会把完整路径塞进
     * {@code getOriginalFilename()}，保留路径会让 Redis 的 {@code filename} <b>tag</b>
     * 字段带上 {@code \} / {@code /} 等特殊字符（将来按文件名过滤会拼出非法查询）；
     * 二是超长文件名会在数据库层被截断或报错。
     * <p>
     * 该值不参与文件系统路径拼接，因此不存在路径穿越风险。
     */
    private String filename;

    /**
     * 文档解析后的纯文本内容（Tika 提取的全部文本）
     * <p>
     * 由 Tika 解析后把各段文本用换行符拼接而成，仅用于留存原文，检索走的是向量库。
     * 处理失败时为 null；文档很大时该字段会占用较多存储与网络传输开销。
     */
    private String content;

    /**
     * 分段数量（经 TokenTextSplitter 切分后的文本块总数）
     * <p>
     * 表示写入向量库的片段条数，可用于排查「文件上传成功但检索不到」的问题：
     * 该值明显偏小（如 0 或 1）通常说明解析出来的文本过少。
     * 仅在处理成功时赋值，其余状态为 null。
     */
    private Integer chunkCount;

    /**
     * 处理状态（0:处理中 1:已完成 2:解析失败 3:向量未生效）
     * <p>
     * 记录插入时即写 0，<b>只有向量写入后回读验证通过才会改写为 1</b>。
     * 因此 status=1 是"确实可被检索到"的承诺，而不只是"代码流程走到了最后一步"。
     * 向量库写入不在数据库事务内，这正是需要回读验证的原因。
     */
    private Integer status;
}
