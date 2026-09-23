package com.solidwaste.disposal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.disposal.entity.DisposalOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 处置订单Mapper
 * <p>
 * 表 {@code t_disposal_order} 的数据访问入口。
 * <p>
 * <b>职责</b>：继承 MyBatis-Plus 的 {@link BaseMapper}，直接获得单条/列表查询、分页、插入、
 * 按主键更新等能力。本模块没有自定义 XML 或注解 SQL，条件与排序一律由 Service 层用
 * {@code LambdaQueryWrapper} / {@code LambdaUpdateWrapper} 组装，便于做到「类型安全 + 字段改名可编译期发现」。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li>订单状态流转（1待确认 → 2已确认 → 3运输中 → 4处置中 → 5已完成，或 6已取消）由 Service 层维护，
 *       Mapper 不做任何状态机校验，也不加乐观锁字段。</li>
 *   <li>并发控制不在本表：接单时对固废的抢占依赖 {@code WasteInfoMapper} 的条件更新
 *       （{@code UPDATE ... WHERE status = 1}），订单表本身不承担防重复职责。</li>
 *   <li>逻辑删除字段 {@code deleted} 由 {@link com.solidwaste.common.BaseEntity} 声明，
 *       MyBatis-Plus 会自动给查询追加 {@code deleted = 0} 条件。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code selectById} / {@code updateById} 只按主键定位，<b>不带任何业务归属条件</b>。
 * 越权校验（例如「这张订单是不是我的」）必须在 Service 层完成，
 * 不能把「能查到订单」当作「有权操作订单」。
 *
 * @author solid-waste
 */
@Mapper
public interface DisposalOrderMapper extends BaseMapper<DisposalOrder> {
}
