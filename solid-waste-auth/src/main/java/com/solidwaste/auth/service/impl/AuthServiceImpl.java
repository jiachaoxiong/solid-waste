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

import java.util.Locale;
import java.util.Set;

/**
 * 认证服务实现类 —— 负责用户登录、注册、Token 管理等认证相关业务逻辑
 * <p>
 * 核心业务流程：
 * <ul>
 *   <li><b>登录</b>：频率检查 → 查询用户 → 密码验证 → 状态检查 → 签发Token</li>
 *   <li><b>注册</b>：用户名唯一性检查 → 密码加密 → 创建用户 → 签发Token</li>
 *   <li><b>获取当前用户</b>：解析Token → 查询用户 → 返回信息</li>
 * </ul>
 * <p>
 * 安全措施：
 * <ul>
 *   <li>密码使用 BCrypt 加密存储，不可逆</li>
 *   <li>登录失败有频率限制，防止暴力破解</li>
 *   <li>账号禁用后无法登录</li>
 * </ul>
 *
 * @author solid-waste
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    /**
     * 允许自助注册的角色白名单
     * <p>
     * 注册接口（/api/auth/register）对未认证用户开放，因此<b>绝不能</b>接受客户端传入的任意角色，
     * 否则任何人不登录即可注册成 ADMIN 从而获得后台全部权限（未授权提权）。
     * ADMIN 账号只能由后台/运维脚本创建。
     */
    private static final Set<String> SELF_REGISTER_ALLOWED_ROLES = Set.of("PRODUCER", "DISPOSER");

    /**
     * 用户数据访问层
     */
    private final UserMapper userMapper;

    /**
     * JWT 工具类 —— 用于生成和解析 Token
     */
    private final JwtUtil jwtUtil;

    /**
     * 登录频率限制器 —— 防止暴力破解
     */
    private final LoginRateLimiter rateLimiter;

    /**
     * 密码加密器 —— 使用 BCrypt 算法进行单向哈希，不可逆
     */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 用户登录 —— 验证用户名和密码，签发 JWT Token
     * <p>
     * 执行步骤：
     * <ol>
     *   <li>频率限制检查 —— 防止同一账号被暴力破解</li>
     *   <li>查询用户 —— 按用户名查找</li>
     *   <li>密码验证 —— 使用 BCrypt 比对待验证密码与存储的密文</li>
     *   <li>状态检查 —— 确认账号未被禁用</li>
     *   <li>签发Token —— 生成包含用户ID、用户名、角色的 JWT</li>
     * </ol>
     *
     * @param loginDTO 登录请求参数
     * @return 包含 Token 和用户信息的登录结果
     * @throws BusinessException 用户名或密码错误、账号被禁用、登录频率过高
     */
    @Override
    public LoginResultVO login(LoginDTO loginDTO) {
        String username = loginDTO.getUsername();

        // 步骤1：频率限制检查，防止暴力破解
        long lockSeconds = rateLimiter.isLocked(username);
        if (lockSeconds > 0) {
            throw new BusinessException("登录尝试过于频繁，请在 " + (lockSeconds / 60 + 1) + " 分钟后重试");
        }

        // 步骤2：查询用户（使用 LambdaQueryWrapper 进行类型安全的条件查询）
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
        if (user == null) {
            // 用户不存在，记录失败次数（不暴露具体是用户名还是密码错误，提高安全性）
            rateLimiter.recordFailure(username);
            throw new BusinessException("用户名或密码错误");
        }

        // 步骤3：验证密码 —— BCrypt 密文比对
        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            // 密码错误，同样记录失败次数
            rateLimiter.recordFailure(username);
            throw new BusinessException("用户名或密码错误");
        }

        // 步骤4：检查账号是否被禁用
        if (user.getStatus() == 0) {
            throw new BusinessException("账号已被禁用，请联系管理员");
        }

        // 步骤5：登录成功，清除失败计数
        rateLimiter.clearAttempts(username);

        // 步骤6：生成 JWT Token（包含用户ID、用户名、角色）
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), user.getEnterpriseId());
    }

    /**
     * 用户注册 —— 创建新用户并自动登录
     * <p>
     * 执行步骤：
     * <ol>
     *   <li>用户名唯一性检查 —— 确保用户名不重复</li>
     *   <li>密码加密 —— 使用 BCrypt 对密码进行单向加密</li>
     *   <li>创建用户记录 —— 插入数据库</li>
     *   <li>签发Token —— 注册成功自动登录</li>
     * </ol>
     * <p>
     * 使用 @Transactional 确保用户创建操作的原子性
     *
     * @param registerDTO 注册请求参数
     * @return 包含 Token 和用户信息的注册结果
     * @throws BusinessException 用户名已存在
     */
    @Override
    @Transactional
    public LoginResultVO register(RegisterDTO registerDTO) {
        // 步骤0：角色白名单校验 —— 防止通过注册接口自封管理员（未授权提权）
        String role = registerDTO.getRole() == null
                ? "" : registerDTO.getRole().trim().toUpperCase(Locale.ROOT);
        if (!SELF_REGISTER_ALLOWED_ROLES.contains(role)) {
            throw new BusinessException(400, "角色不合法，仅支持注册为产废企业(PRODUCER)或处置企业(DISPOSER)");
        }

        // 步骤1：检查用户名是否已存在
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, registerDTO.getUsername()));
        if (count > 0) {
            throw new BusinessException("用户名已存在");
        }

        // 步骤2：创建用户对象并设置属性
        User user = new User();
        user.setUsername(registerDTO.getUsername());
        // 密码使用 BCrypt 加密后存储，不保存明文
        user.setPassword(passwordEncoder.encode(registerDTO.getPassword()));
        user.setPhone(registerDTO.getPhone());
        user.setRole(role);
        user.setStatus(1);  // 默认状态为正常

        // 步骤3：插入数据库（MyBatis-Plus 自动填充 createTime）
        userMapper.insert(user);

        // 步骤4：注册成功，直接生成 JWT Token（注册即登录）
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), null);
    }

    /**
     * 获取当前登录用户信息 —— 从 Token 中解析用户ID并查询最新数据
     * <p>
     * 用于前端页面刷新时恢复用户状态，或获取用户最新信息。
     * 支持直接传入 Bearer Token 格式（自动去除"Bearer "前缀）。
     *
     * @param token Authorization 请求头中的 Token 值
     * @return 用户基本信息
     * @throws BusinessException Token 无效或用户不存在
     */
    @Override
    public LoginResultVO getCurrentUser(String token) {
        // 如果携带 "Bearer " 前缀，先去除
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }
        // 从 Token 中解析出用户ID
        Long userId = jwtUtil.getUserIdFromToken(token);
        // 查询最新的用户信息
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), user.getEnterpriseId());
    }
}
