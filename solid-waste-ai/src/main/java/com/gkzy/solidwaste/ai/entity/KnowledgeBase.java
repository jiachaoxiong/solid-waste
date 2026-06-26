package com.gkzy.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 知识库实体 —— 管理固废法规/政策等知识文档的分类容器
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_knowledge_base")
public class KnowledgeBase extends BaseEntity {

    /** 知识库名称 */
    private String name;

    /** 知识库描述 */
    private String description;

    /** 所属工作空间（0为平台级） */
    private Long workspaceId;

    /** 状态（1:正常 0:停用） */
    private Integer status;
}
