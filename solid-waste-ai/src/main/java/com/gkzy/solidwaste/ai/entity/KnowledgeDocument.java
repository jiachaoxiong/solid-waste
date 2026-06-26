package com.gkzy.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识文档实体 —— 上传到知识库的单个文档及其处理状态
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_knowledge_document")
public class KnowledgeDocument extends BaseEntity {

    /** 关联知识库ID */
    private Long kbId;

    /** 原始文件名 */
    private String filename;

    /** 文档解析后的纯文本内容 */
    private String content;

    /** 分段数量 */
    private Integer chunkCount;

    /** 处理状态（0:处理中 1:已完成 2:失败） */
    private Integer status;
}
