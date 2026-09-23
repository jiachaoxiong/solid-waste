package com.solidwaste.enterprise.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import org.apache.ibatis.annotations.Mapper;

/**
 * 处置企业 Mapper
 * <p>
 * 继承 MyBatis-Plus BaseMapper，自动获得基本的 CRUD 方法。
 * 用于操作 t_disposer_enterprise 表，管理固废处置企业的注册信息。
 * <p>
 * @Mapper 注解标识为 MyBatis Mapper 接口，Spring Boot 启动时自动扫描并注册。
 * <p>
 * <b>关键约定与易踩坑处</b>：
 * <ul>
 *   <li><b>本接口没有自定义方法</b>，能力全部来自 {@code BaseMapper}，无 XML 映射文件；
 *       手写 SQL 必须自行带 {@code deleted = 0} 条件。</li>
 *   <li><b>两个 ID 语义不同</b>：{@code selectById(id)} 的 id 是<b>企业ID</b>，
 *       而 {@code eq(DisposerEnterprise::getUserId, userId)} 里的 userId 是<b>用户ID</b>（JWT 身份）。
 *       处置订单落库用的是企业ID，必须先按 userId 查出实体再取 id。</li>
 *   <li>{@code selectOne(wrapper)} 结果超过一条会抛 {@code TooManyResultsException}
 *       （同账号重复建档时会出现）。</li>
 *   <li>管理端审核接口直接调用本 Mapper 更新 auditStatus，<b>不会清除</b>
 *       {@code DisposerEnterpriseServiceImpl} 上的 Redis 缓存，存在短时数据不一致。</li>
 *   <li>本 Mapper 也被 solid-waste-disposal 模块引用（取企业名称、做归属换算），改动需全局检索。</li>
 * </ul>
 *
 * @see com.solidwaste.enterprise.entity.DisposerEnterprise 对应的实体类
 */
@Mapper
public interface DisposerEnterpriseMapper extends BaseMapper<DisposerEnterprise> {
}
