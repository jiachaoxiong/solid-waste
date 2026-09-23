package com.solidwaste.disposal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.disposal.entity.DisposalProduct;
import org.apache.ibatis.annotations.Mapper;

/**
 * 再生产品Mapper
 * <p>
 * 表 {@code t_disposal_product} 的数据访问入口。
 * <p>
 * <b>职责</b>：继承 MyBatis-Plus 的 {@link BaseMapper}，提供再生产品的单表增删改查能力，
 * 供 {@code DisposalProductServiceImpl} 调用；本 Mapper 无自定义 SQL。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li>删除是<b>软删除</b>：业务上只把 {@code status} 置为 0（下架），不物理删行，
 *       因此这里不需要（也不应）绕开 MyBatis-Plus 的逻辑删除机制。</li>
 *   <li>{@code disposer_id} 存的是<b>处置企业ID</b>而不是用户ID，写入前必须由 Service 层完成
 *       userId → 企业ID 的转换。</li>
 *   <li>列表查询只能返回 {@code status = 1}（上架）的产品，条件由 Service 层显式拼装，
 *       Mapper 不做默认过滤。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code updateById} 会按实体中非 null 的字段全量更新，
 * 更新前务必先查出实体并做归属校验，否则可能被用来覆盖他人企业的产品数据。
 *
 * @author solid-waste
 */
@Mapper
public interface DisposalProductMapper extends BaseMapper<DisposalProduct> {
}
