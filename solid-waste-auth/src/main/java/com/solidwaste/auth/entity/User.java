package com.solidwaste.auth.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 系统用户实体 —— 与数据库 t_user 表映射
 * <p>
 * 继承 {@link BaseEntity}，获得 id、createTime、updateTime、deleted 通用字段。
 * 用户角色分为三类：
 * <ul>
 *   <li>PRODUCER —— 固废产生企业用户</li>
 *   <li>DISPOSER —— 固废处置企业用户</li>
 *   <li>ADMIN —— 系统管理员</li>
 * </ul>
 * <p>
 * 密码使用 BCrypt 加密存储，不可逆向解密，登录时通过密文比对验证
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>密码永不外泄</b>：{@code password} 字段存放的是 BCrypt 密文，
 *       任何响应对象（如 {@code LoginResultVO}）都不得携带该字段。
 *       另外 {@code @Data} 生成的 {@code toString()} 会打印全部字段（含密文），
 *       因此<b>禁止</b>直接 {@code log.info("user={}", user)}，需要日志时只打印 id / username。</li>
 *   <li><b>角色是字符串而非枚举</b>：{@code role} 取值 {@code PRODUCER / DISPOSER / ADMIN}，
 *       由业务层（如自助注册白名单）保证合法性，数据库层没有枚举约束，
 *       因此新增角色需要同时检查 JWT 过滤器、SecurityConfig 的路径规则与前端路由表。</li>
 *   <li><b>逻辑删除</b>：继承自 {@link BaseEntity} 的 {@code deleted} 字段使
 *       {@code deleteById} 变成 UPDATE 而非物理删除；被"删除"的用户行仍在表中，
 *       而唯一索引 {@code uk_username} <b>不含</b> {@code deleted} 列，
 *       因此已删除账号的用户名会一直占位，同名重新注册会在插入时撞唯一索引报错。</li>
 *   <li><b>企业绑定是弱关联</b>：{@code enterpriseId} 只是一个 Long，
 *       没有外键约束，也没有反向的实体对象，跨模块使用时要自行按需查库。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code status} 声明为包装类型 {@code Integer}，
 * 而校验代码写作 {@code user.getStatus() == 0}（自动拆箱）。
 * 数据库该列为 {@code TINYINT DEFAULT 1} 且<b>允许 NULL</b>，
 * 注册路径也总是显式写入 1，所以正常流程不会为 NULL；
 * 但只要有历史数据或人工 SQL 把它置为 NULL，登录就会抛 {@code NullPointerException}
 * （表现为 500 而非友好提示），排查登录异常时应把这一点纳入怀疑范围。
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_user")
public class User extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /**
     * 用户名 —— 全局唯一，用于登录
     * <p>
     * 未标注 {@code @TableField}，依赖 MyBatis-Plus 的驼峰转下划线策略映射到 {@code username} 列。
     * 数据库侧有唯一索引 {@code uk_username} 保证唯一性（不含 {@code deleted} 列）。
     * 登录查询使用等值匹配，是否区分大小写由数据库排序规则决定（建表语句未指定 COLLATE，
     * 取 MySQL 的默认排序规则，通常是 {@code utf8mb4_0900_ai_ci} / {@code utf8mb4_general_ci}，
     * 均为<b>不区分</b>大小写），这与登录限流的计数键不一致，
     * 详见 {@link com.solidwaste.auth.service.LoginRateLimiter} 的类注释。
     */
    private String username;

    /**
     * 密码 —— BCrypt 加密后的密文，不可逆
     * <p>
     * 形如 {@code $2a$10$...}，前 4 个字符标识算法与强度，随后的 22 字符是随机盐，
     * 因此同一个明文每次加密结果都不同，只能用 {@code matches()} 比对，不能用等号比较。
     */
    private String password;

    /**
     * 手机号 —— 用于联系用户和身份验证
     * <p>
     * 数据库未设唯一约束，同一手机号可绑定多个账号。
     */
    private String phone;

    /**
     * 邮箱 —— 可选，用于通知和找回密码
     * <p>
     * 当前注册流程不采集该字段，因此新注册用户此处为 null；
     * 也<b>没有</b>基于邮箱的找回密码能力，不要据此设计前端交互。
     */
    private String email;

    /**
     * 用户角色 —— PRODUCER（产生企业）/ DISPOSER（处置企业）/ ADMIN（管理员）
     * <p>
     * 该值会被写入 JWT 并成为 Spring Security 的权限（自动加 {@code ROLE_} 前缀），
     * 因此<b>修改角色后旧 Token 仍然沿用旧角色</b>，直至 Token 过期或用户重新登录。
     */
    private String role;

    /**
     * 关联企业ID —— 对应 enterprise 表中的企业主键
     * <p>
     * 允许为 null（管理员账号、尚未完善企业资料的账号）；
     * 无外键约束，企业记录被删除后该值不会自动清理。
     */
    private Long enterpriseId;

    /**
     * 账号状态 —— 1-正常，0-禁用（禁用后无法登录）
     * <p>
     * 判定发生在<b>登录时</b>：已签发的 Token 在过期前不会因账号被禁用而失效
     * （JWT 过滤器不查库、不校验 status），禁用只是阻止"下一次登录"。
     * 需要立即踢下线时，必须配合 Token 黑名单或把用户状态写入每次请求的校验链路。
     */
    private Integer status;
}
