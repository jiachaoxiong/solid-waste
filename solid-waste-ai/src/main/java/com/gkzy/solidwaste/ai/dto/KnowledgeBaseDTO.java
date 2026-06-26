package com.gkzy.solidwaste.ai.dto;

import lombok.Data;

/**
 * 知识库创建/更新请求 DTO
 */
@Data
public class KnowledgeBaseDTO {
    /** 知识库名称 */
    private String name;
    /** 知识库描述 */
    private String description;
    /** 所属工作空间ID */
    private Long workspaceId;
}
