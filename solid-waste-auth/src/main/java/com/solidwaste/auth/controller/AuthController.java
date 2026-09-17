package com.solidwaste.auth.controller;

import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.common.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 认证控制器 —— 提供用户登录、注册和获取当前用户信息的 REST API
 * <p>
 * 接口列表：
 * <ul>
 *   <li>POST /api/auth/login —— 用户登录，返回 JWT Token</li>
 *   <li>POST /api/auth/register —— 用户注册，自动返回 JWT Token（注册即登录）</li>
 *   <li>GET /api/auth/current —— 获取当前登录用户信息</li>
 * </ul>
 * <p>
 * 所有接口在 {@link SecurityConfig} 中已配置为无需认证即可访问
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /**
     * 用户登录接口
     * <p>
     * 验证用户名和密码，成功则返回 JWT Token 和用户基本信息。
     * 包含登录频率限制，防止暴力破解。
     *
     * @param loginDTO 登录请求参数（包含用户名和密码，通过 @Valid 校验非空）
     * @return 包含 JWT Token、用户ID、用户名、角色、企业ID 的响应
     */
    @PostMapping("/login")
    public Result<LoginResultVO> login(@Valid @RequestBody LoginDTO loginDTO) {
        LoginResultVO result = authService.login(loginDTO);
        return Result.ok("登录成功", result);
    }

    /**
     * 用户注册接口
     * <p>
     * 校验用户名唯一性，对密码进行 BCrypt 加密后存储，注册成功自动返回 JWT Token。
     * 注册需要提供用户名、密码、手机号、角色和企业名称。
     *
     * @param registerDTO 注册请求参数（通过 @Valid 校验各字段合法性）
     * @return 包含 JWT Token 和用户基本信息的响应
     */
    @PostMapping("/register")
    public Result<LoginResultVO> register(@Valid @RequestBody RegisterDTO registerDTO) {
        LoginResultVO result = authService.register(registerDTO);
        return Result.ok("注册成功", result);
    }

    /**
     * 获取当前登录用户信息
     * <p>
     * 从请求头 Authorization 中提取 Bearer Token，解析后返回用户信息。
     * 用于前端页面刷新时恢复用户状态。
     *
     * @param token Authorization 请求头中的 Bearer Token
     * @return 包含用户基本信息的响应
     */
    @GetMapping("/current")
    public Result<LoginResultVO> currentUser(@RequestHeader("Authorization") String token) {
        LoginResultVO result = authService.getCurrentUser(token);
        return Result.ok(result);
    }
}
