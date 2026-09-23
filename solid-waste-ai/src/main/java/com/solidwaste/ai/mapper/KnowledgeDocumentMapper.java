package com.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.ai.entity.KnowledgeDocument;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识文档 Mapper
 * <p>
 * 继承 MyBatis-Plus BaseMapper，自动获得基本的 CRUD 方法。
 * 用于操作 t_knowledge_document 表，管理上传到知识库的文档记录及其处理状态。
 * <p>
 * @Mapper 注解标识为 MyBatis Mapper 接口，Spring Boot 启动时自动扫描并注册。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>本模块实际使用的方法</b>：{@code insert}（上传时先落一条「处理中」记录，
 *       以便拿到自增主键 {@code id} 作为向量元数据中的 {@code doc_id}）、
 *       {@code updateById}（回写解析文本、分段数与状态）、
 *       {@code selectById}（删除文档前取出 {@code kbId} 用于构造向量过滤条件）、
 *       {@code delete}（按 {@code kbId} 批量清理某知识库下的全部文档）、
 *       {@code deleteById}（删除单个文档）、{@code selectList}（列出知识库下的文档）。</li>
 *   <li><b>先插入再拿 id 的顺序不能颠倒</b>：写入向量库时需要真实的 {@code doc_id}，
 *       而该 ID 由数据库自增生成，因此必须"先插记录 → 拿到回填的主键 → 再向量化"。</li>
 *   <li><b>删除是逻辑删除</b>：{@code KnowledgeDocument} 继承 {@code BaseEntity}，
 *       {@code deleteById} / {@code delete} 都会转成 {@code UPDATE ... SET deleted = 1}，
 *       列表查询自动带上 {@code deleted = 0}。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：逻辑删除后 {@code t_knowledge_document} 中仍留有记录，
 * 而向量库侧是物理删除 —— 二者不存在一致性保障，
 * 若将来需要做「向量与记录对账」，务必以未删除记录为准。
 *
 * @see com.solidwaste.ai.entity.KnowledgeDocument 对应的实体类
 */
@Mapper
public interface KnowledgeDocumentMapper extends BaseMapper<KnowledgeDocument> {
}
