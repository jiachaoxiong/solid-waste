package com.solidwaste.enterprise.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 企业成员视图对象（返回给前端）
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>带 {@code username}</b>：数据库里只存 userId，界面要显示人 —— 用户名在查询侧
 *       通过 {@link com.solidwaste.enterprise.port.UserDirectoryPort} 批量反查，
 *       不落库（用户名会改，历史行必须保持不可变）。</li>
 *   <li><b>带 {@code owner} 标记</b>："企业归属账号"是本表的<b>隐式</b>超级管理员
 *       （{@code t_*_enterprise.user_id} 指向的账号，本表里没有它的行）。
 *       如果不把它列出来，管理员会看到"成员列表里没有我自己"这种显而易见的困惑。</li>
 *   <li><b>带 {@code status}</b>：停用的成员仍要显示（灰掉），否则"这个人怎么不见了"
 *       无法解释；且停用与删除在数据上是两件事（停用可恢复、保留审计）。</li>
 *   <li><b>{@code enterpriseType} / {@code enterpriseId} 不外露</b>：调用方只知道
 *       "我这家企业的成员"，把企业ID回给前端只会给它一个可篡改的字段。</li>
 * </ul>
 */
@Data
public class EnterpriseMemberVO {

    /** 成员记录ID；企业归属账号是隐式成员，该字段为 null */
    private Long id;

    /** 成员用户ID */
    private Long userId;

    /** 登录用户名（批量反查得到；账号已被删除时为"（账号已删除）"） */
    private String username;

    /** 成员角色（ADMIN / STAFF） */
    private String memberRole;

    /** 状态（1=正常 / 0=已停用） */
    private Integer status;

    /** 是否为企业归属账号（隐式超级管理员，不可被停用、不可被移除） */
    private Boolean owner;

    /** 加入时间；企业归属账号为 null（它没有加入这个过程） */
    private LocalDateTime createTime;
}
