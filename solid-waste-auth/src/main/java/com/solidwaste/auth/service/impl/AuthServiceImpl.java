package com.solidwaste.auth.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.entity.User;
import com.solidwaste.auth.mapper.UserMapper;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.auth.service.LoginRateLimiter;
import com.solidwaste.auth.util.JwtUtil;
import com.solidwaste.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证服务实现
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final LoginRateLimiter rateLimiter;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Override
    public LoginResultVO login(LoginDTO loginDTO) {
        String username = loginDTO.getUsername();

        // 频率限制检查：防止暴力破解
        long lockSeconds = rateLimiter.isLocked(username);
        if (lockSeconds > 0) {
            throw new BusinessException("登录尝试过于频繁，请在 " + (lockSeconds / 60 + 1) + " 分钟后重试");
        }

        // 查询用户
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
        if (user == null) {
            rateLimiter.recordFailure(username);
            throw new BusinessException("用户名或密码错误");
        }
        // 验证密码
        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            rateLimiter.recordFailure(username);
            throw new BusinessException("用户名或密码错误");
        }
        if (user.getStatus() == 0) {
            throw new BusinessException("账号已被禁用，请联系管理员");
        }

        // 登录成功，清除失败计数
        rateLimiter.clearAttempts(username);

        // 生成JWT
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), user.getEnterpriseId());
    }

    @Override
    @Transactional
    public LoginResultVO register(RegisterDTO registerDTO) {
        // 检查用户名是否已存在
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, registerDTO.getUsername()));
        if (count > 0) {
            throw new BusinessException("用户名已存在");
        }
        // 创建用户
        User user = new User();
        user.setUsername(registerDTO.getUsername());
        user.setPassword(passwordEncoder.encode(registerDTO.getPassword()));
        user.setPhone(registerDTO.getPhone());
        user.setRole(registerDTO.getRole());
        user.setStatus(1);
        userMapper.insert(user);
        // 生成JWT
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), null);
    }

    @Override
    public LoginResultVO getCurrentUser(String token) {
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }
        Long userId = jwtUtil.getUserIdFromToken(token);
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), user.getEnterpriseId());
    }
}
