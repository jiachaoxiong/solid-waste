package com.gkzy.solidwaste.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 登录响应VO
 */
@Data
@AllArgsConstructor
public class LoginResultVO {

    /** JWT token */
    private String token;

    /** 用户ID */
    private Long userId;

    /** 用户名 */
    private String username;

    /** 角色 */
    private String role;

    /** 关联企业ID */
    private Long enterpriseId;
}
