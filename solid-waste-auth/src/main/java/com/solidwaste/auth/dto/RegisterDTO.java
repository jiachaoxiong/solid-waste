package com.solidwaste.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 注册请求数据传输对象 —— 封装注册接口的请求参数
 * <p>
 * 使用 Jakarta Validation 注解进行参数校验：
 * <ul>
 *   <li>用户名、密码、手机号、角色、企业名称均不能为空</li>
 *   <li>手机号需符合中国大陆手机号格式（1 开头，第二位 3-9，共11位）</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
public class RegisterDTO {

    /**
     * 用户名 —— 注册后不可修改，需保证唯一性
     */
    @NotBlank(message = "用户名不能为空")
    private String username;

    /**
     * 密码 —— 明文传输，服务端使用 BCrypt 加密后存储
     */
    @NotBlank(message = "密码不能为空")
    private String password;

    /**
     * 手机号 —— 用于联系和身份验证，需符合格式：1[3-9]xxxxxxxxx
     */
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    /**
     * 用户角色 —— PRODUCER（产生企业用户）或 DISPOSER（处置企业用户）
     */
    @NotBlank(message = "用户角色不能为空")
    private String role;

    /**
     * 企业名称 —— 注册时同步创建关联企业
     */
    @NotBlank(message = "企业名称不能为空")
    private String enterpriseName;
}
