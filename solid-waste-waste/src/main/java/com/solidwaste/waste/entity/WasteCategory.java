package com.solidwaste.waste.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 固废分类目录实体
 * <p>
 * 对应数据库表 {@code t_waste_category}，以「邻接表」方式承载固废分类的<b>树形结构</b>：
 * 每一行通过 {@code parentId} 指向自己的父分类。分类数据被固废信息
 * （{@code t_waste_info.categoryId}）引用，同时为公开的分类树接口与管理端分类增删改查提供数据。
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>parentId = 0 表示根节点</b>：这是一个约定的哨兵值，不是 null，
 *       也不是表中真实存在的某一行。判断顶层分类必须用 {@code parentId = 0}，而不是 {@code IS NULL}。</li>
 *   <li><b>层级不限深</b>：分类树由业务代码递归构建（见 {@code WasteController#buildTree}），
 *       表结构本身不限制层数；但固废筛选时只会展开一级分类的<b>直接子分类</b>，不会递归到孙级。</li>
 *   <li><b>排序字段 sortOrder</b>：只影响前端展示顺序，各查询统一按其升序返回；
 *       取值允许重复（无唯一约束），重复行的先后由数据库返回顺序决定，并不稳定。</li>
 *   <li><b>逻辑删除</b>：{@code deleted} 由基类 {@link BaseEntity} 的 {@code @TableLogic} 提供，
 *       {@code deleteById} 实际执行的是 UPDATE 置删除位而非物理删除。
 *       历史固废记录仍保留着对已删分类的引用，所以详情接口可能出现「分类名称查不到（为 null）」的情况。</li>
 *   <li><b>无外键约束</b>：新增分类不校验 {@code parentId} 是否存在，
 *       删除分类也不校验是否仍有固废在用，这些一致性约束都需要调用方自行保证。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>{@code parentId} 理论上非空；若库中允许 null，建树时的
 *       {@code c.getParentId().equals(parentId)} 会抛 NPE，请保证该列非空。</li>
 *   <li>分类编码 {@code categoryCode} <b>没有唯一约束</b>，写入重复编码不会被拦截。</li>
 *   <li>若数据成环（A 的父是 B、B 的父是 A），这些节点从根节点出发不可达，
 *       表现为「分类树里凭空少了几项」而不是抛错，排查时容易被误判为查询条件写错。</li>
 * </ul>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_waste_category")
public class WasteCategory extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /** 父分类ID */
    private Long parentId;

    /** 分类名称 */
    private String categoryName;

    /** 分类编码 */
    private String categoryCode;

    /** 分类描述 */
    private String description;

    /** 排序 */
    private Integer sortOrder;
}
