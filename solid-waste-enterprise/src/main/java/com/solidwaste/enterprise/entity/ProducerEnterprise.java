package com.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 固废产生企业实体 —— 存储固废产生企业的完整信息
 * <p>
 * 产生企业是固废的源头，如工厂、建筑工地、医院等。
 * 可以在平台上发布固废信息，寻找处置企业进行处理。
 * 包含企业基本信息、地理位置（经纬度）、行业类型等核心字段。
 * 继承 BaseEntity 获得 id/createTime/updateTime/isDeleted 等通用字段。
 * <p>
 * 使用 @Data 生成 getter/setter，@EqualsAndHashCode(callSuper = true) 包含父类字段的 equals/hashCode，
 * @TableName 映射到 MySQL 表 t_producer_enterprise。
 * <p>
 * <b>关键约定（务必区分两个 ID）</b>：
 * <ul>
 *   <li>{@link #userId} 是<b>用户ID</b>，归属于 t_user 表的账号，也是 JWT 中携带的身份；
 *       业务接口拿到的一律是用户ID，必须先用它查出本记录，才能得到企业ID。</li>
 *   <li>{@code id}（继承自 BaseEntity）才是<b>企业ID</b>，是固废表 t_waste_info.producer_id、
 *       订单表 t_disposal_order.producer_id 以及管理端企业列表所引用的值。</li>
 *   <li>两者都是 Long，编译器无法帮你区分 —— 把 userId 当作企业ID 去查询会「查不到任何数据」
 *       而不是报错，这是本模块最容易踩的坑（参见 solid-waste-disposal 中的同类注释）。</li>
 * </ul>
 * <p>
 * <b>审核状态</b>：{@link #auditStatus} 取值为 0-待审 / 1-已通过 / 2-已驳回，
 * 与 {@code AuditStatusEnum} 一一对应；本字段<b>没有数据库默认值</b>，
 * 新增记录时业务代码必须显式赋 0，否则会写入 NULL 导致管理端按状态筛选时漏掉该企业。
 * <p>
 * <b>使用时注意</b>：
 * <ul>
 *   <li>删除走父类的 {@code @TableLogic deleted}，物理行仍在表中；统一社会信用代码等唯一索引
 *       会与已删除数据冲突，重名/重码需要在业务层自行校验。</li>
 *   <li>本表与 t_disposer_enterprise 的 id <b>各自独立自增</b>，同一数值可能同时存在于两张表，
 *       管理端合并列表因此必须配合 type 字段使用（见 {@code EnterpriseAdminMapper}）。</li>
 *   <li>产生企业与"用户"是<b>一对一</b>关系（一个账号最多一条企业资料），代码里用
 *       {@code selectOne} 按 userId 查询；若脏数据导致查出多条，{@code selectOne} 会直接抛异常。</li>
 * </ul>
 *
 * @see com.solidwaste.common.BaseEntity 公共基础实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_producer_enterprise")
public class ProducerEnterprise extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /** 关联用户ID（外键，关联用户表） */
    /**
     * 关联用户ID（外键，关联用户表） —— 补充说明：
     * <p>
     * 这是登录账号的<b>用户ID</b>（JWT 中的身份），<b>不是</b>本实体的 {@code id}（企业ID）。
     * 接口层只能拿到用户ID，需先按本字段查出企业记录，再用 {@code getId()} 去关联固废、订单等业务数据。
     * <p>
     * 注意：本字段在业务上唯一（一账号一企业），但数据库未强制唯一约束，重复数据会让
     * {@code selectOne} 抛出 TooManyResultsException。
     */
    private Long userId;

    /** 企业名称 */
    /** 企业名称 —— 列表展示与关键词搜索的匹配字段 */
    private String enterpriseName;

    /** 统一社会信用代码（18位，用于企业身份认证） */
    /**
     * 补充说明 —— 该字段（18位统一社会信用代码）的校验与唯一性约定：
     * <p>
     * 注意：当前 DTO 与实体<b>都没有格式校验</b>，长度与字符集完全由前端保证；
     * 如需唯一性约束，要注意逻辑删除后旧记录仍占用该值（见 BaseEntity 的 deleted 说明）。
     */
    private String creditCode;

    /** 企业详细地址 */
    /** 企业详细地址 —— 对外公开字段之一，公开接口会原样返回 */
    private String address;

    /** 省份 */
    /** 省份 —— 用于按地域筛选/统计 */
    private String province;

    /** 城市 */
    /** 城市 —— 固废市场按城市筛选时先查本表定位企业，再回查固废 */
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
    /** 联系电话 —— 对外公开字段之一，属于联系方式，公开接口未做脱敏 */
    private String contactPhone;

    /** 行业类型（如 "化工"、"建筑"、"制造"、"医疗" 等） */
    /** 补充说明：该字段为产生企业特有，处置企业实体无对应列，UNION 合并时以 NULL 占位 */
    private String industryType;

    /** 营业执照文件URL（上传后返回的OSS地址） */
    /** 补充说明：仅供管理员审核时核验，公开详情接口刻意不返回该字段 */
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
    /** 补充说明：企业状态与审核状态相互独立 —— 审核通过(1) 不代表企业仍在营业(1) */
    private Integer status;

    /** 审核状态（0:待审 1:已通过 2:已驳回） */
    /**
     * 补充说明 —— 审核状态的写入方与重置规则：
     * <p>
     * 由管理端 {@code AdminEnterpriseController} 的 approve / reject 接口写入；
     * 企业每次提交信息变更（{@code updateEnterprise}）都会被<b>重置为 0</b>，
     * 因此"改完资料后列表里又变成待审核"是预期行为而非缺陷。
     * <p>
     * 注意：本字段允许为 NULL（数据库未必有默认值），管理端按 auditStatus 筛选时，
     * NULL 记录既不属于待审也不会被 0/1/2 任何一个条件命中。
     */
    private Integer auditStatus;
}
