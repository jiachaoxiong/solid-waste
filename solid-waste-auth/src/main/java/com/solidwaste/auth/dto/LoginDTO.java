package com.solidwaste.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 登录请求数据传输对象 —— 封装登录接口的请求参数
 * <p>
 * 使用 Jakarta Validation 注解进行参数校验，非空校验在 Controller 层由 @Valid 触发
 *
 * @author solid-waste
 */
@Data
public class LoginDTO {

    /**
     * 用户名 —— 不能为空
     */
    @NotBlank(message = "用户名不能为空")
    private String username;

    /**
     * 密码 —— 不能为空，明文传输，服务端使用 BCrypt 比对
     */
    @NotBlank(message = "密码不能为空")
    private String password;
}
