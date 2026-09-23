package com.solidwaste.enterprise.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import org.apache.ibatis.annotations.Mapper;

/**
 * 产生企业 Mapper
 * <p>
 * 继承 MyBatis-Plus BaseMapper，自动获得基本的 CRUD 方法。
 * 用于操作 t_producer_enterprise 表，管理固废产生企业的注册信息。
 * <p>
 * @Mapper 注解标识为 MyBatis Mapper 接口，Spring Boot 启动时自动扫描并注册。
 * <p>
 * <b>关键约定与易踩坑处</b>：
 * <ul>
 *   <li><b>本接口没有自定义方法</b>，全部能力来自 {@code BaseMapper}，因此也<b>没有 XML 映射文件</b>；
 *       新增手写 SQL 时需自己带上 {@code deleted = 0}（逻辑删除只对 MP 生成的方法生效）。</li>
 *   <li><b>两个 ID 语义不同</b>：{@code selectById(id)} 中的 id 是<b>企业ID</b>（实体主键），
 *       而"查当前登录用户的企业"必须用条件查询 {@code eq(ProducerEnterprise::getUserId, userId)} ——
 *       这里的 userId 是<b>用户ID</b>（JWT 身份）。两者都是 Long，传错只会查不到数据、不会报错。</li>
 *   <li>{@code selectOne(wrapper)} 要求结果<b>至多一条</b>：按 userId 查询时若同账号存在多条企业资料
 *       （并发首次提交等），会直接抛 {@code TooManyResultsException}，而不是返回第一条。</li>
 *   <li>继承来的 {@code selectById} / {@code selectOne} 会自动追加 {@code deleted = 0}；
 *       {@code deleteById} 实际执行的是 UPDATE 置位 deleted，不是物理删除。</li>
 *   <li>本 Mapper 被管理端审核接口与处置模块（查询企业名称）等多处共用，
 *       修改方法签名前需全局检索调用点。</li>
 * </ul>
 *
 * @see com.solidwaste.enterprise.entity.ProducerEnterprise 对应的实体类
 */
@Mapper
public interface ProducerEnterpriseMapper extends BaseMapper<ProducerEnterprise> {
}
