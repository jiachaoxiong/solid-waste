package com.solidwaste.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 登录/注册响应视图对象 —— 统一认证成功后的返回数据结构
 * <p>
 * 包含 JWT Token 和用户基本信息，前端接收到后：
 * <ul>
 *   <li>将 Token 存储到 localStorage，后续请求通过 Authorization 头携带</li>
 *   <li>将用户信息存入状态管理（如 Pinia），用于页面权限控制和用户信息展示</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
@AllArgsConstructor
public class LoginResultVO {

    /**
     * JWT Token —— 用于后续 API 请求的身份认证，格式为 Bearer Token
     */
    private String token;

    /**
     * 用户ID —— 数据库主键
     */
    private Long userId;

    /**
     * 用户名 —— 用于前端展示
     */
    private String username;

    /**
     * 用户角色 —— PRODUCER（产生企业）、DISPOSER（处置企业）、ADMIN（管理员）
     */
    private String role;

    /**
     * 关联企业ID —— 产生企业或处置企业对应的企业主键，管理员为 null
     */
    private Long enterpriseId;
}
