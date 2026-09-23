package com.solidwaste.waste.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.waste.entity.WasteInfo;
import org.apache.ibatis.annotations.Mapper;

/**
 * 固废信息Mapper
 * <p>
 * 对应实体 {@link WasteInfo}（表 {@code t_waste_info}），继承 MyBatis-Plus 的
 * {@code BaseMapper} 直接获得单表 CRUD 与分页能力，<b>本接口未声明任何自定义方法</b>，
 * 也没有配套的 XML 映射文件 —— 复杂查询一律通过 {@code LambdaQueryWrapper} 在业务层拼装。
 *
 * <p><b>关键约定</b>
 * <ul>
 *   <li>{@code @Mapper} 标注后由 MyBatis 扫描注册为代理 Bean，可直接注入使用；
 *       不要手工 {@code new} 实现类。</li>
 *   <li>所有由本接口生成的方法都受实体基类 {@code @TableLogic} 影响：
 *       {@code deleteById} 是<b>逻辑删除</b>（UPDATE 置删除位），
 *       {@code selectXxx} 会自动追加 {@code deleted = 0} 条件。</li>
 *   <li>insert / update 会触发 {@code AuditMetaObjectHandler} 自动填充时间与审计字段，
 *       调用方无需（也不应）手工设置 createTime / updateTime / createdBy / updatedBy。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>由于<b>没有任何手写 SQL</b>，此处不存在 SQL 注入面；一旦后续新增 {@code @Select}
 *       并用字符串拼接条件，就必须改为 {@code #{}} 占位符传参。</li>
 *   <li>{@code selectList(null)} 会查询全表，固废表数据量增长后代价很高，
 *       生产代码中调用时务必带上有效条件。</li>
 *   <li>本接口无状态、由 MyBatis 以线程安全方式复用，不要在实现或默认方法中保存可变状态。</li>
 * </ul>
 */
@Mapper
public interface WasteInfoMapper extends BaseMapper<WasteInfo> {
}
