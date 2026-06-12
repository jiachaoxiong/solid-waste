package com.gkzy.solidwaste.auth.service;

import com.gkzy.solidwaste.auth.dto.LoginDTO;
import com.gkzy.solidwaste.auth.dto.LoginResultVO;
import com.gkzy.solidwaste.auth.dto.RegisterDTO;

/**
 * 认证服务接口
 */
public interface AuthService {

    /** 用户登录 */
    LoginResultVO login(LoginDTO loginDTO);

    /** 用户注册 */
    LoginResultVO register(RegisterDTO registerDTO);

    /** 获取当前用户信息 */
    LoginResultVO getCurrentUser(String token);
}
