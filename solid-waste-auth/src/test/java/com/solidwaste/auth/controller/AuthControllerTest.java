package com.solidwaste.auth.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.GlobalExceptionHandler;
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

import static org.mockito.ArgumentMatchers.any;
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
