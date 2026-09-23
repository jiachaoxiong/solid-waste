package com.solidwaste.ai.dto;

import lombok.Data;

/**
 * 知识库创建/更新请求 DTO
 * <p>
 * 用于接收前端创建或更新知识库时的表单数据，
 * 包含知识库的基本元信息（名称、描述、所属工作空间）。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>只用于「创建」</b>：当前只有
 *       {@code com.solidwaste.ai.controller.AiController#createKnowledgeBase} 使用本类，
 *       <b>没有对应的更新接口</b>，因此不存在「按 id 更新」的语义 ——
 *       本类也刻意没有 id 字段，避免调用方误以为可以拿它改已有记录。</li>
 *   <li><b>workspaceId 的服务端兜底</b>：为 null 时由
 *       {@code KnowledgeServiceImpl#create} 兜底为 {@code 0}（平台级），
 *       所以 DTO 里不传工作空间不会报错，而是落到平台空间。</li>
 *   <li><b>字段名即入库字段名</b>：DTO 字段与 {@code KnowledgeBase} 实体同名，
 *       便于后续用 BeanUtil 整体拷贝；改名时必须同步两处。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：本类<b>没有任何校验注解</b>，{@code name} 为 null 或空串也会直接落库；
 * 需要「名称必填」这类约束时必须在服务层补校验，不能指望参数校验框架。
 */
@Data
public class KnowledgeBaseDTO {
    /**
     * 知识库名称（必填）
     * <p>
     * 语义上必填，但代码层面<b>未做非空校验</b>，传 null 会原样写入数据库。
     */
    private String name;
    /**
     * 知识库描述（可选，说明知识库的用途和内容范围）
     * <p>
     * 允许为 null；仅用于管理端展示，不参与任何检索逻辑。
     */
    private String description;
    /**
     * 所属工作空间ID（0表示平台级知识库）
     * <p>
     * 为 null 时服务层兜底为 {@code 0L}；正整数表示某个具体工作空间。
     * 注意这里不校验该工作空间是否存在，传入不存在的ID同样能创建成功。
     */
    private Long workspaceId;
}
