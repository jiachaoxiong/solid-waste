package com.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 企业成员实体 —— 对应表 t_enterprise_member
 * <p>
 * <b>为什么需要这张表</b>：本系统原本是「一个企业一个账号」的模型 ——
 * 企业归属靠 {@code t_producer_enterprise.user_id} / {@code t_disposer_enterprise.user_id}
 * 单点绑定，{@code t_user.enterprise_id} 是历史遗留的弱关联（无外键、运行时代码从不写入）。
 * 一家企业有多个员工时，员工账号既不属于任何企业，也无法与同事互相识别，
 * 于是「记忆按人私有 + 同企业内手动转交」在数据上无从谈起。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>企业身份是二元组</b>：{@code enterpriseType} + {@code enterpriseId}。
 *       产生企业与处置企业分属两张表、id 空间彼此独立（产生企业 1 ≠ 处置企业 1），
 *       只存 enterpriseId 会把两家企业的人混成一家。</li>
 *   <li><b>不走 {@code t_user.enterprise_id}</b>：那列没有外键、运行时从不写，
 *       启用它会与 {@code uk_username}（一个账号一个用户名）下的既有假定纠缠不清；
 *       归属一律查本表。</li>
 *   <li><b>企业归属账号是隐式的超级管理员</b>：{@code t_*_enterprise.user_id} 指向的账号
 *       天然是本企业管理员，无需在本表插一行 —— 这样历史数据不用迁移就能继续工作。</li>
 *   <li><b>停用而非删除</b>：{@code status = 0}。成员被停用后其历史记忆与审计仍需可查，
 *       真删行会让"这个人的记忆去哪了"变成无解问题。</li>
 *   <li><b>不继承 BaseEntity</b>：本表用 {@code status} 表达有效性，
 *       没有 BaseEntity 的 {@code deleted} 逻辑删除列（@TableLogic 会去查不存在的列而报错），
 *       与 {@code AiConversation} 同样是"独立实体"的先例。</li>
 *   <li><b>时间字段依赖数据库默认值</b>：{@code create_time} / {@code update_time} 由
 *       DDL 的 DEFAULT CURRENT_TIMESTAMP (ON UPDATE) 维护，插入时不显式赋值。</li>
 * </ul>
 *
 * @see com.solidwaste.enterprise.mapper.EnterpriseMemberMapper
 */
@Data
@TableName("t_enterprise_member")
public class EnterpriseMember implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 企业类型：产生企业 */
    public static final String TYPE_PRODUCER = "PRODUCER";

    /** 企业类型：处置企业 */
    public static final String TYPE_DISPOSER = "DISPOSER";

    /** 成员角色：企业管理员（可管理成员、转交记忆） */
    public static final String ROLE_ADMIN = "ADMIN";

    /** 成员角色：普通员工 */
    public static final String ROLE_STAFF = "STAFF";

    /** 状态：正常 */
    public static final Integer STATUS_ENABLED = 1;

    /** 状态：已停用 */
    public static final Integer STATUS_DISABLED = 0;

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 企业类型（PRODUCER / DISPOSER） */
    private String enterpriseType;

    /** 企业ID（对应类型表主键，不是用户ID） */
    private Long enterpriseId;

    /** 成员用户ID（t_user.id） */
    private Long userId;

    /** 成员角色（ADMIN / STAFF） */
    private String memberRole;

    /** 状态（1=正常 / 0=已停用） */
    private Integer status;

    /** 创建时间（数据库默认值） */
    private LocalDateTime createTime;

    /** 更新时间（数据库默认值 ON UPDATE） */
    private LocalDateTime updateTime;

    /** 创建人用户ID */
    private Long createdBy;

    /** 更新人用户ID */
    private Long updatedBy;
}
