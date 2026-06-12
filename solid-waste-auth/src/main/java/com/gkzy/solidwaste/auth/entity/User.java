package com.gkzy.solidwaste.auth.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 系统用户实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_user")
public class User extends BaseEntity {

    /** 用户名 */
    private String username;

    /** 密码(BCrypt加密) */
    private String password;

    /** 手机号 */
    private String phone;

    /** 邮箱 */
    private String email;

    /** 角色：PRODUCER-产生企业, DISPOSER-处置企业, ADMIN-管理员 */
    private String role;

    /** 关联企业ID */
    private Long enterpriseId;

    /** 状态：1-正常, 0-禁用 */
    private Integer status;
}
