package com.solidwaste.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.entity.User;
import com.solidwaste.auth.mapper.UserMapper;
import com.solidwaste.auth.service.LoginRateLimiter;
import com.solidwaste.auth.util.JwtUtil;
import com.solidwaste.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 认证服务实现类单元测试 —— 使用 Mockito 模拟依赖，验证登录、注册、获取当前用户逻辑
 *
 * @author solid-waste
 */
@DisplayName("认证服务实现 AuthServiceImpl 单元测试")
@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private JwtUtil jwtUtil;

    @Mock
    private LoginRateLimiter rateLimiter;

    @InjectMocks
    private AuthServiceImpl authService;

    /**
     * 测试用的 BCrypt 密码编码器 —— 与实际业务保持一致
     */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 测试用 Token 常量
     */
    private static final String TEST_TOKEN = "test.jwt.token";

    private User createTestUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("testuser");
        user.setPassword(passwordEncoder.encode("password123"));
        user.setRole("PRODUCER");
        user.setStatus(1);
        user.setEnterpriseId(100L);
        user.setPhone("13800138000");
        return user;
    }

    private LoginDTO createLoginDTO(String username, String password) {
        LoginDTO dto = new LoginDTO();
        dto.setUsername(username);
        dto.setPassword(password);
        return dto;
    }

    private RegisterDTO createRegisterDTO() {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername("newuser");
        dto.setPassword("password123");
        dto.setPhone("13900139000");
        dto.setRole("PRODUCER");
        dto.setEnterpriseName("测试企业");
        return dto;
    }

    @Nested
    @DisplayName("login 登录")
    class LoginTests {

        @Test
        @DisplayName("登录成功应返回 Token 和用户信息")
        void loginSuccess_ShouldReturnTokenAndUserInfo() {
            // given
            LoginDTO loginDTO = createLoginDTO("testuser", "password123");
            User user = createTestUser();

            when(rateLimiter.isLocked("testuser")).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(user);
            when(jwtUtil.generateToken(eq(1L), eq("testuser"), eq("PRODUCER"))).thenReturn(TEST_TOKEN);

            // when
            LoginResultVO result = authService.login(loginDTO);

            // then
            assertThat(result.getToken()).isEqualTo(TEST_TOKEN);
            assertThat(result.getUserId()).isEqualTo(1L);
            assertThat(result.getUsername()).isEqualTo("testuser");
            assertThat(result.getRole()).isEqualTo("PRODUCER");
            assertThat(result.getEnterpriseId()).isEqualTo(100L);

            // 验证调用
            verify(rateLimiter).clearAttempts("testuser");
            verify(jwtUtil).generateToken(1L, "testuser", "PRODUCER");
        }

        @Test
        @DisplayName("用户名不存在时应抛出业务异常")
        void loginWithUnknownUser_ShouldThrowException() {
            // given
            LoginDTO loginDTO = createLoginDTO("unknown", "password");
            when(rateLimiter.isLocked("unknown")).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            // when / then
            assertThatThrownBy(() -> authService.login(loginDTO))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("用户名或密码错误");

            // 验证记录了一次失败
            verify(rateLimiter).recordFailure("unknown");
            // 不应签发 Token
            verify(jwtUtil, never()).generateToken(anyLong(), anyString(), anyString());
        }

        @Test
        @DisplayName("密码错误时应抛出业务异常")
        void loginWithWrongPassword_ShouldThrowException() {
            // given
            LoginDTO loginDTO = createLoginDTO("testuser", "wrongPassword");
            User user = createTestUser();

            when(rateLimiter.isLocked("testuser")).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(user);

            // when / then
            assertThatThrownBy(() -> authService.login(loginDTO))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("用户名或密码错误");

            // 验证记录了一次失败
            verify(rateLimiter).recordFailure("testuser");
        }

        @Test
        @DisplayName("账号被禁用时应抛出业务异常")
        void loginWithDisabledAccount_ShouldThrowException() {
            // given
            LoginDTO loginDTO = createLoginDTO("testuser", "password123");
            User user = createTestUser();
            user.setStatus(0); // 禁用

            when(rateLimiter.isLocked("testuser")).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(user);

            // when / then
            assertThatThrownBy(() -> authService.login(loginDTO))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("账号已被禁用，请联系管理员");

            // 密码正确但被禁用，不应记录失败
            verify(rateLimiter, never()).recordFailure("testuser");
        }

        @Test
        @DisplayName("频率限制触发时应抛出业务异常")
        void loginWhenRateLimited_ShouldThrowException() {
            // given
            LoginDTO loginDTO = createLoginDTO("testuser", "password");
            // 模拟已锁定 300 秒
            when(rateLimiter.isLocked("testuser")).thenReturn(300L);

            // when / then
            assertThatThrownBy(() -> authService.login(loginDTO))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("登录尝试过于频繁");

            // 不应查询数据库
            verify(userMapper, never()).selectOne(any());
        }

        /**
         * 限流 key 归一化 —— 堵住「变换大小写/空格即可放大可尝试次数」的漏洞。
         * <p>
         * 背景：MySQL 默认排序规则不区分大小写且忽略首尾空格，于是 {@code Admin}、
         * {@code admin}、{@code " admin "} 命中<b>同一个账号</b>；而限流器按传入字符串
         * 原样拼 Redis key，不归一化时三者会记在<b>三个</b>计数键上，
         * 攻击者只要变换写法就能把「5 分钟 5 次」放大成数倍。
         * <p>
         * 反事实：把 {@code normalizeRateLimitKey} 改回直接用原始用户名 → 本组用例失败。
         */
        @Test
        @DisplayName("限流 key 必须归一化：大写/带空格的用户名应与原用户名共用同一个计数键")
        void rateLimitKeyMustBeNormalized() {
            // given：库里的账号是 "admin"，攻击者用各种写法尝试
            User user = createTestUser();
            user.setUsername("admin");
            user.setPassword(passwordEncoder.encode("password123"));

            when(rateLimiter.isLocked("admin")).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(user);

            // when：依次用三种写法各失败一次
            for (String variant : new String[]{"admin", "Admin", "  ADMIN  "}) {
                assertThatThrownBy(() -> authService.login(createLoginDTO(variant, "wrong")))
                        .isInstanceOf(BusinessException.class);
            }

            // then：三次失败必须落在同一个计数键上（否则阈值被稀释）
            verify(rateLimiter, times(3)).recordFailure("admin");
            verify(rateLimiter, never()).recordFailure("Admin");
            verify(rateLimiter, never()).recordFailure("  ADMIN  ");
        }

        @Test
        @DisplayName("限流 key 归一化不得改变查库行为：仍用原始用户名查询")
        void normalizationMustNotAffectDatabaseQuery() {
            User user = createTestUser();
            when(rateLimiter.isLocked(anyString())).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(user);

            authService.login(createLoginDTO("TestUser", "password123"));

            // 查库用的是原始值，限流用的是归一化值 —— 两者职责分离
            verify(rateLimiter).isLocked("testuser");
            verify(rateLimiter).clearAttempts("testuser");
        }

        @Test
        @DisplayName("用户名为 null 时限流 key 回退为空串，不得抛 NPE")
        void nullUsernameMustNotBreakRateLimiter() {
            when(rateLimiter.isLocked("")).thenReturn(0L);
            when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            assertThatThrownBy(() -> authService.login(createLoginDTO(null, "x")))
                    .isInstanceOf(BusinessException.class);

            verify(rateLimiter).isLocked("");
            verify(rateLimiter).recordFailure("");
        }
    }

    @Nested
    @DisplayName("register 注册")
    class RegisterTests {

        @Test
        @DisplayName("注册成功应创建用户并返回 Token")
        void registerSuccess_ShouldCreateUserAndReturnToken() {
            // given
            RegisterDTO registerDTO = createRegisterDTO();
            when(userMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
            // userMapper.insert() 是 mock，不会回设 user.getId()
            // 所以 generateToken 的第一个参数为 null，使用 any() 匹配
            when(jwtUtil.generateToken(any(), eq("newuser"), eq("PRODUCER"))).thenReturn(TEST_TOKEN);

            // when
            LoginResultVO result = authService.register(registerDTO);

            // then
            assertThat(result.getToken()).isEqualTo(TEST_TOKEN);
            assertThat(result.getUsername()).isEqualTo("newuser");
            assertThat(result.getRole()).isEqualTo("PRODUCER");

            // 验证用户被插入数据库
            ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
            verify(userMapper).insert(userCaptor.capture());
            User savedUser = userCaptor.getValue();
            assertThat(savedUser.getUsername()).isEqualTo("newuser");
            assertThat(savedUser.getRole()).isEqualTo("PRODUCER");
            assertThat(savedUser.getStatus()).isEqualTo(1);
            // 密码应为 BCrypt 加密后的密文，不是明文
            assertThat(savedUser.getPassword()).isNotEqualTo("password123");
        }

        @Test
        @DisplayName("用户名已存在时应抛出业务异常")
        void registerWithExistingUsername_ShouldThrowException() {
            // given
            RegisterDTO registerDTO = createRegisterDTO();
            when(userMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);

            // when / then
            assertThatThrownBy(() -> authService.register(registerDTO))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("用户名已存在");

            // 不应插入数据
            verify(userMapper, never()).insert(any(User.class));
        }
    }

    @Nested
    @DisplayName("getCurrentUser 获取当前用户")
    class GetCurrentUserTests {

        @Test
        @DisplayName("有效 Token 应返回用户信息")
        void getCurrentUser_ValidToken_ShouldReturnUserInfo() {
            // given
            String bearerToken = "Bearer " + TEST_TOKEN;
            User user = createTestUser();

            when(jwtUtil.getUserIdFromToken(TEST_TOKEN)).thenReturn(1L);
            when(userMapper.selectById(1L)).thenReturn(user);

            // when
            LoginResultVO result = authService.getCurrentUser(bearerToken);

            // then
            assertThat(result.getUserId()).isEqualTo(1L);
            assertThat(result.getUsername()).isEqualTo("testuser");
            assertThat(result.getRole()).isEqualTo("PRODUCER");
            assertThat(result.getEnterpriseId()).isEqualTo(100L);
        }

        @Test
        @DisplayName("不带 Bearer 前缀的 Token 也能正确解析")
        void getCurrentUser_TokenWithoutBearerPrefix_ShouldWork() {
            // given
            User user = createTestUser();
            when(jwtUtil.getUserIdFromToken(TEST_TOKEN)).thenReturn(1L);
            when(userMapper.selectById(1L)).thenReturn(user);

            // when
            LoginResultVO result = authService.getCurrentUser(TEST_TOKEN);

            // then
            assertThat(result.getUserId()).isEqualTo(1L);
        }

        @Test
        @DisplayName("Token 对应的用户不存在时应抛出业务异常")
        void getCurrentUser_UserNotFound_ShouldThrowException() {
            // given
            when(jwtUtil.getUserIdFromToken(TEST_TOKEN)).thenReturn(999L);
            when(userMapper.selectById(999L)).thenReturn(null);

            // when / then
            assertThatThrownBy(() -> authService.getCurrentUser(TEST_TOKEN))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("用户不存在");
        }
    }
}
