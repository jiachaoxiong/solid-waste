package com.solidwaste.transport.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.transport.entity.TransportRoute;
import org.apache.ibatis.annotations.Mapper;

/**
 * 运输路线Mapper
 * <p>
 * <b>职责</b>：{@code t_transport_route} 表的数据访问层，直接继承 MyBatis-Plus 的
 * {@link BaseMapper}，无需手写 SQL 即可获得单表增删改查与分页能力。
 * <p>
 * <b>关键约定与注意</b>
 * <ul>
 *   <li>实体上的 {@code @TableLogic} 逻辑删除字段生效：{@code deleteById} 实际执行的是
 *       把 {@code deleted} 置 1 的 UPDATE，而非物理 DELETE。</li>
 *   <li>当前业务只用到 {@code insert}（缓存未命中时落库），没有自定义查询方法，
 *       因此不存在配套的 XML 映射文件；后续若新增方法，注意命名不要与 BaseMapper 冲突。</li>
 *   <li>插入时 {@code createTime/updateTime/createdBy/updatedBy} 由自动填充处理器赋值，
 *       Mapper 层无需关心。</li>
 * </ul>
 */
@Mapper
public interface RouteMapper extends BaseMapper<TransportRoute> {
}
