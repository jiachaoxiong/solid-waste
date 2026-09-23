package com.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.ai.entity.KnowledgeBase;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库 Mapper
 * <p>
 * 继承 MyBatis-Plus BaseMapper，自动获得基本的 CRUD 方法。
 * 用于操作 t_knowledge_base 表，管理固废法规/政策等知识文档的分类容器。
 * <p>
 * @Mapper 注解标识为 MyBatis Mapper 接口，Spring Boot 启动时自动扫描并注册。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>本模块实际使用的方法</b>：{@code insert}（创建知识库）、
 *       {@code selectById}（上传文档与删除前校验存在性）、
 *       {@code deleteById}（删除知识库）、{@code selectList}（按工作空间列列表）；
 *       其余 {@code BaseMapper} 方法属于框架兜底能力，当前无人调用。</li>
 *   <li><b>删除是逻辑删除</b>：{@code KnowledgeBase} 继承 {@code BaseEntity} 且带
 *       {@code @TableLogic}，{@code deleteById} 实际执行的是
 *       {@code UPDATE ... SET deleted = 1}，记录仍留在表中；同时所有查询会自动附加
 *       {@code deleted = 0} 条件，因此删掉的知识库不会再被 select 系列方法命中。</li>
 *   <li><b>手写 SQL 不享受上述保护</b>：若将来在 XML 中写 SQL，必须自行带上
 *       {@code deleted = 0}，否则会把逻辑删除的数据查出来。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：删除知识库是<b>跨存储</b>操作（向量库 + 本表），
 * 逻辑删除无法与向量库的物理删除构成原子事务，详见 {@code KnowledgeServiceImpl#delete}。
 *
 * @see com.solidwaste.ai.entity.KnowledgeBase 对应的实体类
 */
@Mapper
public interface KnowledgeBaseMapper extends BaseMapper<KnowledgeBase> {
}
