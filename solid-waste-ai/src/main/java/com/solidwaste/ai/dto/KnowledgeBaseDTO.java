package com.solidwaste.ai.dto;

import lombok.Data;

/**
 * 知识库创建/更新请求 DTO
 * <p>
 * 用于接收前端创建或更新知识库时的表单数据，
 * 包含知识库的基本元信息（名称、描述、所属工作空间）。
 */
@Data
public class KnowledgeBaseDTO {
    /** 知识库名称（必填） */
    private String name;
    /** 知识库描述（可选，说明知识库的用途和内容范围） */
    private String description;
    /** 所属工作空间ID（0表示平台级知识库） */
    private Long workspaceId;
}
