package com.solidwaste.waste.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 固废信息实体
 * <p>
 * 固废管理模块的核心数据实体，记录产生企业发布的每一条固废信息。
 * 包含固废的基本属性（名称、分类、数量）、存放位置坐标、危害等级和生命周期状态。
 * 对应数据库表 t_waste_info。
 *
 * <p>状态流转说明：
 * <ul>
 *   <li>1-待处置：发布后的初始状态，公开市场可见</li>
 *   <li>2-处置中：已有处置企业提交方案并确认</li>
 *   <li>3-已处置：处置完成</li>
 *   <li>0-已下架：产生企业主动下架</li>
 * </ul>
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>producerId 存的是企业ID，不是用户ID</b>：它对应 {@code t_producer_enterprise.id}。
 *       JWT 中只有 userId，因此所有按归属鉴权的代码都必须先完成 userId → 企业ID 的换算
 *       （见 {@code WasteServiceImpl#assertWasteOwner}），拿 userId 直接与它比较永远不会相等。</li>
 *   <li><b>categoryId 的层级不确定</b>：既可能指向一级分类，也可能指向二级分类。
 *       本字段自身不做层级归一化 —— 是筛选逻辑在发现「传进来的是一级分类」时
 *       才主动展开出全部子分类再 IN 查询。</li>
 *   <li><b>逻辑删除</b>：{@code deleted} 由基类 {@link BaseEntity} 提供并标注 {@code @TableLogic}，
 *       MyBatis-Plus 生成的查询会自动追加 {@code deleted = 0}；手写 SQL 必须自行带上该条件，
 *       否则会把已逻辑删除的数据一并查出。</li>
 *   <li><b>审计字段自动填充</b>：createTime / updateTime / createdBy / updatedBy 由
 *       {@code AuditMetaObjectHandler} 在 insert / update 时填充，业务代码不应手工赋值；
 *       唯独 {@code publishTime} 是<b>业务时间</b>（对外展示的发布时间），
 *       必须由业务代码显式写入，两者语义不同，不要混用。</li>
 *   <li><b>数量用 BigDecimal</b>：{@code quantity} 使用 BigDecimal 而非 double，
 *       避免二进制浮点误差；比较时用 {@code compareTo}，不要用 {@code ==} 或 {@code equals}。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>状态码（1/2/3/0）与 {@code WasteStatusEnum} 一一对应，判断请使用枚举常量；
 *       枚举的 {@code ordinal()} 是声明顺序（PUBLISHED/PROCESSING/COMPLETED/OFFLINE 对应 0/1/2/3），
 *       与状态码<b>完全不一致</b>，禁止混用。</li>
 *   <li>状态 2（处置中）是在处置企业「抢占」固废成功的那一刻写入的
 *       （条件更新 {@code WHERE status = 1}），<b>早于</b>产生企业确认处置方案；
 *       所以看到 2 只代表「已被接单占用」，并不代表产废方已经确认。</li>
 *   <li>状态 2/3 的固废<b>目前仍可被本企业修改或下架</b>：业务层只校验归属、不校验状态。
 *       若业务上要求「被接单后禁止修改」，需在业务层自行补充校验，不能依赖本实体。</li>
 *   <li>{@code images} 存的是 JSON 数组字符串而非多值列，使用前需自行反序列化；
 *       写入非法 JSON 不会被数据库层拦截，读取时可能抛解析异常。</li>
 *   <li>{@code longitude} / {@code latitude} 允许为 null（发布时非必填），
 *       依赖坐标做距离排序或运输路线计算的功能必须先判空。</li>
 *   <li>本类由 {@code @Data} 生成基于全部字段（含父类，因 {@code callSuper = true}）的
 *       {@code toString()}，日志中直接打印实体会输出全部业务字段，敏感场景请只打印 id。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_waste_info")
public class WasteInfo extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /** 产生企业ID */
    private Long producerId;

    /** 固废分类ID */
    private Long categoryId;

    /** 固废名称 */
    private String wasteName;

    /** 固废编码 */
    private String wasteCode;

    /** 数量(吨) */
    private BigDecimal quantity;

    /** 计量单位 */
    private String unit;

    /** 产生周期 */
    private String generationCycle;

    /** 存放地址 */
    private String storageAddress;

    /** 存放地经度 */
    private BigDecimal longitude;

    /** 存放地纬度 */
    private BigDecimal latitude;

    /** 主要成分 */
    private String composition;

    /**
     * 备注说明 —— 发布/编辑固废时填写的补充信息
     * <p>
     * 与 {@link #composition}（主要成分）是两回事，不要混用：
     * 前者是"这堆固废是什么组成的"，后者是"还有什么需要说明的"。
     * 该列由 V3 迁移补上 —— 在此之前前端的「备注说明」输入框填了会被静默丢弃。
     */
    private String description;

    /** 危害等级：1一般,2关注,3危险 */
    private Integer hazardLevel;

    /** 实物图片(JSON) */
    private String images;

    /** 状态：1待处置,2处置中,3已处置,0已下架 */
    private Integer status;

    /** 发布时间 */
    private LocalDateTime publishTime;
}
