package com.gkzy.solidwaste.auth.controller;

import com.gkzy.solidwaste.auth.dto.LoginDTO;
import com.gkzy.solidwaste.auth.dto.LoginResultVO;
import com.gkzy.solidwaste.auth.dto.RegisterDTO;
import com.gkzy.solidwaste.auth.service.AuthService;
import com.gkzy.solidwaste.common.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 认证控制器 —— 登录、注册
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /** 用户登录 */
    @PostMapping("/login")
    public Result<LoginResultVO> login(@Valid @RequestBody LoginDTO loginDTO) {
        LoginResultVO result = authService.login(loginDTO);
        return Result.ok("登录成功", result);
    }

    /** 用户注册 */
    @PostMapping("/register")
    public Result<LoginResultVO> register(@Valid @RequestBody RegisterDTO registerDTO) {
        LoginResultVO result = authService.register(registerDTO);
        return Result.ok("注册成功", result);
    }

    /** 获取当前登录用户信息 */
    @GetMapping("/current")
    public Result<LoginResultVO> currentUser(@RequestHeader("Authorization") String token) {
        LoginResultVO result = authService.getCurrentUser(token);
        return Result.ok(result);
    }
}
