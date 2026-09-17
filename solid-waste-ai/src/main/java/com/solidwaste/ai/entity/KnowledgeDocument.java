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
 * 文档的生命周期：上传 → 处理中(0) → 已完成(1) 或 失败(2)。
 *
 * @see com.solidwaste.ai.entity.KnowledgeBase 所属的知识库实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_knowledge_document")
public class KnowledgeDocument extends BaseEntity {

    /** 关联知识库ID（外键，关联 t_knowledge_base 表） */
    private Long kbId;

    /** 原始文件名（保留用户上传时的原始文件名） */
    private String filename;

    /** 文档解析后的纯文本内容（Tika 提取的全部文本） */
    private String content;

    /** 分段数量（经 TokenTextSplitter 切分后的文本块总数） */
    private Integer chunkCount;

    /** 处理状态（0:处理中 1:已完成 2:失败） */
    private Integer status;
}
