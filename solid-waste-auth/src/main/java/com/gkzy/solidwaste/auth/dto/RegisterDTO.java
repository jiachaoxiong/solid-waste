package com.gkzy.solidwaste.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 注册请求DTO
 */
@Data
public class RegisterDTO {

    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;

    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    /** 角色：PRODUCER-产生企业, DISPOSER-处置企业 */
    @NotBlank(message = "用户角色不能为空")
    private String role;

    /** 企业名称 */
    @NotBlank(message = "企业名称不能为空")
    private String enterpriseName;
}
