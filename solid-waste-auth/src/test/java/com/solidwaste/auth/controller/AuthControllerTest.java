package com.solidwaste.auth.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.GlobalExceptionHandler;
import com.solidwaste.common.util.ClientIpResolver;
import com.solidwaste.common.util.RedisRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证控制器单元测试 —— 使用 MockMvc 独立模式模拟 HTTP 请求，验证接口层行为
 * <p>
 * 使用 MockMvcBuilders.standaloneSetup() 避免加载完整 Spring 上下文，
 * 不依赖 @SpringBootConfiguration，可在子模块中独立运行。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("认证控制器 AuthController 单元测试")
class AuthControllerTest {

    /** MockMvc —— Spring MVC 测试核心入口 */
    private MockMvc mockMvc;

    /** Jackson 序列化工具 —— 真实实例 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 模拟 AuthService */
    @Mock
    private AuthService authService;

    /**
     * 限流器 Mock —— 默认放行，限流用例单独覆盖
     * <p>
     * 返回值语义：{@code >= 0} 为放行（剩余次数），{@code -1} 为超限。
     */
    @Mock
    private RedisRateLimiter rateLimiter;

    /**
     * 客户端 IP 解析器 Mock —— 防伪造语义由 {@code ClientIpResolverTest} 覆盖，
     * 这里固定返回一个 IP 让限流 key 可预期。
     */
    @Mock
    private ClientIpResolver clientIpResolver;

    /** 被测试的控制器 */
    @InjectMocks
    private AuthController authController;

    /** 测试用 Token */
    private static final String TEST_TOKEN = "test.jwt.token";

    /**
     * 每次测试前构建 MockMvc，注册全局异常处理器以正确处理 BusinessException
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        // 默认放行；限流相关用例会单独覆盖该 stub
        lenient().when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class)))
                .thenReturn(19L);
        lenient().when(clientIpResolver.resolve(any())).thenReturn("203.0.113.1");
    }

    @Nested
    @DisplayName("POST /api/auth/login 登录")
    class LoginTests {

        @Test
        @DisplayName("登录成功应返回 200 和 Token")
        void loginSuccess_ShouldReturn200AndToken() throws Exception {
            LoginDTO loginDTO = new LoginDTO();
            loginDTO.setUsername("testuser");
            loginDTO.setPassword("password123");

            LoginResultVO loginResult = new LoginResultVO(
                    TEST_TOKEN, 1L, "testuser", "PRODUCER", 100L);
            when(authService.login(any(LoginDTO.class))).thenReturn(loginResult);

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(loginDTO)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.token").value(TEST_TOKEN))
                    .andExpect(jsonPath("$.data.userId").value(1))
                    .andExpect(jsonPath("$.data.username").value("testuser"))
                    .andExpect(jsonPath("$.data.role").value("PRODUCER"));
        }

        @Test
        @DisplayName("业务异常应返回错误码和消息")
        void loginWithBusinessException_ShouldReturnErrorCode() throws Exception {
            LoginDTO loginDTO = new LoginDTO();
            loginDTO.setUsername("testuser");
            loginDTO.setPassword("wrong");

            when(authService.login(any(LoginDTO.class)))
                    .thenThrow(new BusinessException("用户名或密码错误"));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(loginDTO)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(500))
                    .andExpect(jsonPath("$.message").value("用户名或密码错误"));
        }

        @Test
        @DisplayName("单 IP 登录超过 20 次/分钟应返回 429，且不得调用服务层（不浪费 BCrypt）")
        void loginOverIpLimit_ShouldReturn429AndSkipService() throws Exception {
            LoginDTO loginDTO = new LoginDTO();
            loginDTO.setUsername("testuser");
            loginDTO.setPassword("password123");

            when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(-1L);

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(loginDTO)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(429));

            // 关键断言：被限流的请求连服务层都不能进 —— BCrypt 是 CPU 敏感操作
            verify(authService, never()).login(any(LoginDTO.class));
        }

        @Test
        @DisplayName("登录限流必须按客户端 IP 维度计数，且与注册计数器隔离")
        void loginRateLimitMustUseIpKeyAndOwnPrefix() throws Exception {
            LoginDTO loginDTO = new LoginDTO();
            loginDTO.setUsername("testuser");
            loginDTO.setPassword("password123");
            when(authService.login(any(LoginDTO.class)))
                    .thenReturn(new LoginResultVO(TEST_TOKEN, 1L, "testuser", "PRODUCER", 100L));

            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(loginDTO)))
                    .andExpect(status().isOk());

            // 维度是 IP 而非用户名 —— 否则分布式撞库（每账号试一两次）完全不受约束
            verify(rateLimiter).tryAcquire(
                    org.mockito.ArgumentMatchers.eq("rate:auth:login:203.0.113.1"),
                    org.mockito.ArgumentMatchers.eq(20),
                    any(Duration.class));
        }
    }

    @Nested
    @DisplayName("POST /api/auth/register 注册")
    class RegisterTests {

        @Test
        @DisplayName("注册成功应返回 200 和 Token")
        void registerSuccess_ShouldReturn200AndToken() throws Exception {
            RegisterDTO registerDTO = new RegisterDTO();
            registerDTO.setUsername("newuser");
            registerDTO.setPassword("password123");
            registerDTO.setPhone("13800138000");
            registerDTO.setRole("PRODUCER");
            registerDTO.setEnterpriseName("测试企业");

            LoginResultVO result = new LoginResultVO(
                    TEST_TOKEN, 1L, "newuser", "PRODUCER", null);
            when(authService.register(any(RegisterDTO.class))).thenReturn(result);

            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(registerDTO)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.token").value(TEST_TOKEN));
        }

        @Test
        @DisplayName("单 IP 注册超过 5 次/分钟应返回 429，且不得写库")
        void registerOverIpLimit_ShouldReturn429AndSkipService() throws Exception {
            RegisterDTO registerDTO = new RegisterDTO();
            registerDTO.setUsername("newuser");
            registerDTO.setPassword("password123");
            registerDTO.setPhone("13800138000");
            registerDTO.setRole("PRODUCER");
            registerDTO.setEnterpriseName("测试企业");

            when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(-1L);

            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(registerDTO)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(429));

            verify(authService, never()).register(any(RegisterDTO.class));
        }

        @Test
        @DisplayName("弱口令（纯数字）应被拒绝，返回 400")
        void registerWeakPassword_ShouldReturn400() throws Exception {
            RegisterDTO registerDTO = new RegisterDTO();
            registerDTO.setUsername("newuser");
            registerDTO.setPassword("12345678");   // 长度够，但没有字母
            registerDTO.setPhone("13800138000");
            registerDTO.setRole("PRODUCER");
            registerDTO.setEnterpriseName("测试企业");

            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(registerDTO)))
                    .andExpect(status().isBadRequest());

            // 弱口令不该走到服务层
            verify(authService, never()).register(any(RegisterDTO.class));
        }

        @Test
        @DisplayName("过短密码应被拒绝，返回 400")
        void registerTooShortPassword_ShouldReturn400() throws Exception {
            RegisterDTO registerDTO = new RegisterDTO();
            registerDTO.setUsername("newuser");
            registerDTO.setPassword("ab1");        // 少于 8 位
            registerDTO.setPhone("13800138000");
            registerDTO.setRole("PRODUCER");
            registerDTO.setEnterpriseName("测试企业");

            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(registerDTO)))
                    .andExpect(status().isBadRequest());

            verify(authService, never()).register(any(RegisterDTO.class));
        }

        @Test
        @DisplayName("超长用户名应被拒绝（它会被拼进 Redis 限流 key）")
        void registerOverlongUsername_ShouldReturn400() throws Exception {
            RegisterDTO registerDTO = new RegisterDTO();
            registerDTO.setUsername("u".repeat(64));   // 超过 32 字符上限
            registerDTO.setPassword("password123");
            registerDTO.setPhone("13800138000");
            registerDTO.setRole("PRODUCER");
            registerDTO.setEnterpriseName("测试企业");

            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(registerDTO)))
                    .andExpect(status().isBadRequest());

            verify(authService, never()).register(any(RegisterDTO.class));
        }
    }

    @Nested
    @DisplayName("GET /api/auth/current 获取当前用户")
    class CurrentUserTests {

        @Test
        @DisplayName("有效 Token 应返回用户信息")
        void currentUser_ValidToken_ShouldReturnUserInfo() throws Exception {
            LoginResultVO result = new LoginResultVO(
                    TEST_TOKEN, 1L, "testuser", "PRODUCER", 100L);
            when(authService.getCurrentUser("Bearer " + TEST_TOKEN)).thenReturn(result);

            mockMvc.perform(get("/api/auth/current")
                            .header("Authorization", "Bearer " + TEST_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.userId").value(1))
                    .andExpect(jsonPath("$.data.username").value("testuser"))
                    .andExpect(jsonPath("$.data.role").value("PRODUCER"))
                    .andExpect(jsonPath("$.data.enterpriseId").value(100));
        }
    }
}
