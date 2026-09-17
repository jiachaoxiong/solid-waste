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
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_user")
public class User extends BaseEntity {

    /**
     * 用户名 —— 全局唯一，用于登录
     */
    private String username;

    /**
     * 密码 —— BCrypt 加密后的密文，不可逆
     */
    private String password;

    /**
     * 手机号 —— 用于联系用户和身份验证
     */
    private String phone;

    /**
     * 邮箱 —— 可选，用于通知和找回密码
     */
    private String email;

    /**
     * 用户角色 —— PRODUCER（产生企业）/ DISPOSER（处置企业）/ ADMIN（管理员）
     */
    private String role;

    /**
     * 关联企业ID —— 对应 enterprise 表中的企业主键
     */
    private Long enterpriseId;

    /**
     * 账号状态 —— 1-正常，0-禁用（禁用后无法登录）
     */
    private Integer status;
}
