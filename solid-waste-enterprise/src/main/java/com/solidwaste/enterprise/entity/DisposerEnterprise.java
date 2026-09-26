package com.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 固废处置企业实体 —— 存储固废处置企业的完整信息
 * <p>
 * 处置企业具备固废处理能力，可接收产生企业发布的固废信息。
 * 包含企业基本信息、地理位置（经纬度）、年处置能力、可处置废物类型、
 * 资质许可证等核心字段。继承 BaseEntity 获得 id/createTime/updateTime/isDeleted 等通用字段。
 * <p>
 * 使用 @Data 生成 getter/setter，@EqualsAndHashCode(callSuper = true) 包含父类字段的 equals/hashCode，
 * @TableName 映射到 MySQL 表 t_disposer_enterprise。
 * <p>
 * <b>关键约定（务必区分两个 ID）</b>：
 * <ul>
 *   <li>{@link #userId} 是<b>用户ID</b>（登录账号 / JWT 身份），接口层拿到的是它；
 *       必须先用它查出本记录，才能得到企业ID。</li>
 *   <li>{@code id}（继承自 BaseEntity）才是<b>企业ID</b>，是处置订单 t_disposal_order.disposer_id、
 *       管理端合并列表中的 id，也是公开详情接口 /api/public/enterprise/disposer/{id} 的入参。</li>
 *   <li>二者类型都是 Long，混用不会编译报错，只会表现为「查不到数据」，排查时优先怀疑这里。</li>
 * </ul>
 * <p>
 * <b>审核状态</b>：{@link #auditStatus} 取值为 0-待审 / 1-已通过 / 2-已驳回（对应 AuditStatusEnum）；
 * 企业资料每次变更都会被业务层重置为 0，需管理员重新审核。
 * <p>
 * <b>与产生企业实体的差异</b>：本表用 {@link #disposalTypes} / {@link #disposalCapacity} 描述处置能力，
 * <b>没有</b> industryType 列；管理端 UNION ALL 合并时必须用 NULL 占位补齐列数，否则两侧列不对齐会报错。
 * <p>
 * <b>缓存注意</b>：本实体会被 {@code DisposerEnterpriseServiceImpl} 放进 Redis（键 enterprise::disposer:...），
 * 而 Spring 的 RedisCache 默认用 <b>JDK 序列化</b>存对象 —— 因此<b>本类必须显式声明 {@code serialVersionUID}</b>
 * （见下方字段）。<b>不要</b>以为"父类 BaseEntity 声明了 1L 就够了"：
 * {@code serialVersionUID} <b>不会被子类继承</b>，每个可序列化类各算各的 ——
 * 2026-09-26 的事故正是踩了这个误解：V3 给本类加了 {@code description} 字段，
 * 编译期算出的 UID 随之改变，Redis 里的历史缓存值全部无法反序列化，
 * 「企业信息」页整页空白 + 500，而数据库里的数据完好无损。
 *
 * @see com.solidwaste.common.BaseEntity 公共基础实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposer_enterprise")
public class DisposerEnterprise extends BaseEntity {

    /**
     * 序列化版本号 —— <b>必须显式声明，不要删、不要改</b>
     * <p>
     * 本类是<b>唯一被缓存的实体</b>（{@code @Cacheable}），一旦省略此字段，
     * JVM 会按"字段 + 方法结构"自动算一个 UID，<b>加/删一个字段它就会变</b>，
     * 于是 Redis 里的历史值全部反序列化失败（表现为接口 500，且因缓存当时没有 TTL 而<b>永不恢复</b>）。
     * <p>
     * 显式固定为 1L 后，新增字段对旧缓存是<b>兼容</b>的：JDK 反序列化会把缺失字段留空，
     * 多余字段忽略。排查现场见 {@code CacheConfig} 的类注释与账本第 34 条。
     */
    private static final long serialVersionUID = 1L;

    /** 关联用户ID（外键，关联用户表） */
    /**
     * 补充说明 —— 该列是用户ID，不是企业ID：
     * <p>
     * 这是<b>用户ID</b>（登录账号 / JWT 身份），<b>不是</b>本实体的 {@code id}（企业ID）。
     * 处置订单落库用的是企业ID，因此 {@code submitPlan} 等场景必须先按本字段换算。
     * <p>
     * 注意：一个账号只应有一条处置企业资料（代码用 {@code selectOne} 查询），
     * 若出现重复数据，{@code selectOne} 会抛出 TooManyResultsException 而非返回第一条。
     */
    private Long userId;

    /** 企业名称 */
    /** 企业名称 —— 列表展示与关键词搜索的匹配字段 */
    private String enterpriseName;

    /** 统一社会信用代码（18位，用于企业身份认证） */
    /** 补充说明：18位统一社会信用代码，当前无格式与唯一性校验，校验责任在前端 */
    private String creditCode;

    /** 企业详细地址 */
    /** 企业详细地址 —— 对外公开字段之一，公开接口会原样返回 */
    private String address;

    /** 省份 */
    /** 省份 —— 用于按地域筛选/统计 */
    private String province;

    /** 城市 */
    /** 城市 —— 用于按地域筛选与地图展示 */
    private String city;

    /** 区县 */
    /** 区县 —— 更细粒度的地域定位 */
    private String district;

    /** 企业经度坐标（用于地图展示和空间检索） */
    private BigDecimal longitude;

    /** 企业纬度坐标（用于地图展示和空间检索） */
    private BigDecimal latitude;

    /** 联系人姓名 */
    /** 联系人姓名 —— 对外公开字段之一 */
    private String contactPerson;

    /** 联系电话 */
    /** 联系电话 —— 对外公开字段之一，公开接口未做脱敏处理 */
    private String contactPhone;

    /** 年处置能力（单位：吨） */
    /** 补充说明：对应数据库列 disposal_capacity，公开接口以 annualCapacity 字段对外返回 */
    private BigDecimal disposalCapacity;

    /** 可处置固废类型（JSON 数组格式，存储分类ID列表） */
    /**
     * 补充说明 —— 该字段的存储形态与使用限制：
     * <p>
     * 本字段是<b>字符串</b>而非结构化列，数据库侧无法按分类精确过滤，只能应用层解析；
     * 当前公开接口同时把它当作 disposalMethod 与 wasteTypes 返回，语义略显含糊，
     * 前端展示时需自行取舍。
     */
    private String disposalTypes;

    /** 处置许可证文件URL（上传后返回的OSS地址） */
    /** 补充说明：仅供管理员审核资质时核验，公开详情接口刻意不返回该字段 */
    private String licenseUrl;

    /**
     * 企业简介
     * <p>
     * 由 V3 迁移补上的列 —— 在此之前「企业信息」页的「企业简介」输入框填了会被静默丢弃。
     * 公开详情接口目前返回的是占位符 {@code "-"}（见 {@code PublicEnterpriseController}），
     * 若要让公开页展示真实简介，需要同步改那一处。
     */
    private String description;

    /** 企业状态（1:正常 0:停用） */
    /** 补充说明：与审核状态相互独立，审核通过不代表仍在营业 */
    private Integer status;

    /** 审核状态（0:待审 1:已通过 2:已驳回） */
    /**
     * 补充说明 —— 审核状态的写入方与缓存影响：
     * <p>
     * 由管理端审核接口写入；企业每次更新资料都会被 {@code updateEnterprise} 重置为 0。
     * <p>
     * 注意：查询本实体的两个方法都带 Redis 缓存，审核状态变更（走 Mapper 直更，不经过 Service）
     * <b>不会</b>清除 enterprise::disposer:userId:{userId} 这类缓存，
     * 若前端发现审核状态未及时刷新，属于缓存未失效的已知现象。
     */
    private Integer auditStatus;
}
