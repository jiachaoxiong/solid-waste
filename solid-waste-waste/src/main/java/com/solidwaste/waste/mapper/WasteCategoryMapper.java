package com.solidwaste.waste.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.waste.entity.WasteCategory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 固废分类Mapper
 * <p>
 * 对应实体 {@link WasteCategory}（表 {@code t_waste_category}），继承 MyBatis-Plus 的
 * {@code BaseMapper} 提供单表 CRUD，<b>未声明任何自定义方法</b>，也没有配套 XML 映射文件。
 * 分类树由业务层一次性查出全部记录后在内存中递归拼装，因此这里不需要按层级查询的专用方法。
 *
 * <p><b>关键约定</b>
 * <ul>
 *   <li>由 {@code @Mapper} 扫描注册为代理 Bean，直接注入使用即可。</li>
 *   <li>{@code deleteById} 受基类 {@code @TableLogic} 影响，执行的是<b>逻辑删除</b>：
 *       记录仍在表中，只是查询时被自动过滤；因此「删除分类后重新添加同名分类」不会报唯一冲突。</li>
 *   <li>insert / update 会触发审计字段自动填充，调用方不要手工赋值。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>本接口<b>没有</b>级联删除或树形查询能力；级联删除目前由 Controller 手工逐条删除子分类实现，
 *       且只删一层，不会递归到孙级。</li>
 *   <li>分类表数据量小，业务层常直接 {@code selectList} 全量加载后建树；
 *       若后续分类数量显著增长，需要改为按层级懒加载或加缓存，否则每次请求都会全表扫描。</li>
 * </ul>
 */
@Mapper
public interface WasteCategoryMapper extends BaseMapper<WasteCategory> {
}
