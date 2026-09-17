package com.solidwaste.auth.service;

import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;

/**
 * 认证服务接口 —— 定义用户认证相关的核心业务方法
 * <p>
 * 提供登录、注册和获取当前用户信息三个核心功能。
 * 登录包含频率限制保护，注册自动完成用户创建和 Token 签发。
 *
 * @author solid-waste
 */
public interface AuthService {

    /**
     * 用户登录 —— 验证用户名和密码，生成 JWT Token
     *
     * @param loginDTO 登录请求参数（用户名、密码）
     * @return 登录结果（Token + 用户基本信息）
     * @throws com.solidwaste.common.BusinessException 用户名或密码错误、账号被禁用、登录频率过高
     */
    LoginResultVO login(LoginDTO loginDTO);

    /**
     * 用户注册 —— 创建用户账号并自动登录
     *
     * @param registerDTO 注册请求参数（用户名、密码、手机号、角色、企业名称）
     * @return 注册结果（Token + 用户基本信息）
     * @throws com.solidwaste.common.BusinessException 用户名已存在
     */
    LoginResultVO register(RegisterDTO registerDTO);

    /**
     * 获取当前登录用户信息 —— 从 Token 中解析用户ID并查询最新数据
     *
     * @param token Authorization 请求头中的 Bearer Token
     * @return 用户基本信息
     * @throws com.solidwaste.common.BusinessException Token 无效或用户不存在
     */
    LoginResultVO getCurrentUser(String token);
}
