package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 知识库实体 —— 管理固废法规/政策等知识文档的分类容器
 * <p>
 * <b>职责</b>：对应数据库表 {@code t_knowledge_base}，是 RAG（检索增强生成）流程中
 * 「检索范围」的划分单位。一个知识库下可以挂载多个 {@link KnowledgeDocument}，
 * 每个文档被切分后的向量片段都会带上 {@code kb_id} 元数据，
 * 因此可以在对话时通过 {@code kb_id == N} 过滤条件把检索范围限定在某个知识库内。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>与向量库的对应关系</b>：本表只是「元数据目录」，真正的向量数据存在
 *       Redis Stack 的向量索引中（索引名与 key 前缀由 {@code spring.ai.vectorstore.redis.*} 配置决定，
 *       默认索引 {@code solid-waste-rag}、前缀 {@code kb:}）。删除知识库时必须
 *       <b>先删向量、再删文档记录、最后删知识库</b>，否则会留下无法通过界面清理的孤儿向量。</li>
 *   <li><b>元数据字段</b>：向量侧的过滤字段注册在
 *       {@code com.solidwaste.ai.config.AiConfig#vectorStore}，其中 {@code kb_id} 声明为
 *       numeric 类型，因此过滤表达式必须写成 {@code kb_id == 1} 这种<b>数值</b>形式，
 *       不能加引号（字符串形式匹配不上 numeric 字段）。</li>
 *   <li><b>工作空间</b>：{@code workspaceId} 用于多租户/多空间隔离，{@code 0} 约定为平台级知识库；
 *       查询接口默认按该字段过滤，跨空间查询需要显式传入目标空间ID。</li>
 *   <li><b>逻辑删除</b>：继承 {@link BaseEntity}，删除是逻辑删除（{@code deleted} 置 1），
 *       但向量库的删除是<b>物理删除</b>且不可回滚 —— 二者语义不一致，
 *       即便事务回滚，向量也可能已经被删掉，无法随之恢复。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>
 * <ul>
 *   <li>本类字段上没有加任何校验注解（如 {@code @NotBlank}），
 *       {@code name} 为 null 或空串同样能落库，校验需由上层补足。</li>
 *   <li>{@code @Data} 生成的 {@code toString()} 会输出全部字段，日志中打印实体请只打 id。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.entity.KnowledgeDocument 知识库下的文档实体
 * @see com.solidwaste.ai.knowledge.KnowledgeService 知识库的业务入口
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_knowledge_base")
public class KnowledgeBase extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /**
     * 知识库名称
     * <p>
     * 面向管理员的展示名（如「京津冀固废政策法规」），用于在前端下拉框中区分不同知识库。
     * 数据库未声明唯一约束，<b>允许重名</b>，因此不能拿名称当业务主键使用。
     */
    private String name;

    /**
     * 知识库描述
     * <p>
     * 说明该知识库收录的内容范围，供管理员维护时辨识；可为 null（创建时不传即为空）。
     * 该字段<b>不参与检索</b>，仅作展示用。
     */
    private String description;

    /**
     * 所属工作空间（0为平台级）
     * <p>
     * 多空间隔离维度；创建时若前端未传，服务层会兜底为 {@code 0}（平台级）。
     * 约定 {@code 0} 表示平台公共知识库，所有空间可见。注意该字段是<b>Long 包装类型</b>，
     * 直接参与运算前需判空（数据库老数据可能为 NULL）。
     */
    private Long workspaceId;

    /**
     * 状态（1:正常 0:停用）
     * <p>
     * 查询列表时只会返回 {@code status = 1} 的记录，因此把知识库置为 0 等同于「软下线」：
     * 记录仍在库中、可被手工恢复，但不会再出现在管理端列表中。
     * 该字段<b>不影响向量库</b>，停用后已入库的向量仍可被检索到。
     */
    private Integer status;
}
