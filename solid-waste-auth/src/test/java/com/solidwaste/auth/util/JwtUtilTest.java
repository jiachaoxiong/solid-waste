package com.solidwaste.auth.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JWT 工具类单元测试 —— 验证 Token 的生成、解析和验证功能
 *
 * @author solid-waste
 */
@DisplayName("JWT 工具类 JwtUtil 单元测试")
class JwtUtilTest {

    /**
     * 测试用的密钥 —— 至少 256 位（32 字节）
     */
    private static final String TEST_SECRET = "this-is-a-test-secret-key-for-jwt-unit-testing-min-256-bits!!";

    /**
     * Token 过期时间：1 小时（毫秒）
     */
    private static final long TEST_EXPIRATION = 3600000L;

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        // 使用反射注入测试配置值，避免依赖 Spring 上下文
        ReflectionTestUtils.setField(jwtUtil, "secret", TEST_SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expiration", TEST_EXPIRATION);
    }

    @Nested
    @DisplayName("generateToken 生成 Token")
    class GenerateTokenTests {

        @Test
        @DisplayName("应生成非空且格式正确的 Token（三段式：header.payload.signature）")
        void generateToken_ShouldProduceValidFormat() {
            String token = jwtUtil.generateToken(1L, "testuser", "PRODUCER");

            assertThat(token).isNotNull().isNotEmpty();
            // JWT 格式：三段以点分隔
            String[] parts = token.split("\\.");
            assertThat(parts).hasSize(3);
        }

        @Test
        @DisplayName("不同用户ID应生成不同的 Token")
        void generateToken_DifferentUsers_ShouldProduceDifferentTokens() {
            String token1 = jwtUtil.generateToken(1L, "user1", "PRODUCER");
            String token2 = jwtUtil.generateToken(2L, "user2", "DISPOSER");

            assertThat(token1).isNotEqualTo(token2);
        }

        @Test
        @DisplayName("相同参数不同时间应生成不同的 Token（因为 iat 时间戳不同）")
        void generateToken_SameParameters_ShouldProduceDifferentTokens() {
            String token1 = jwtUtil.generateToken(1L, "user", "PRODUCER");
            // JWT iat 精确到秒，需等待至少 1.5 秒确保跨秒
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            String token2 = jwtUtil.generateToken(1L, "user", "PRODUCER");

            assertThat(token1).isNotEqualTo(token2);
        }
    }

    @Nested
    @DisplayName("getUserIdFromToken 获取用户ID")
    class GetUserIdTests {

        @Test
        @DisplayName("应正确解析出 Token 中的用户ID")
        void getUserId_ShouldReturnCorrectId() {
            String token = jwtUtil.generateToken(123L, "user", "PRODUCER");

            Long userId = jwtUtil.getUserIdFromToken(token);

            assertThat(userId).isEqualTo(123L);
        }
    }

    @Nested
    @DisplayName("getRoleFromToken 获取角色")
    class GetRoleTests {

        @Test
        @DisplayName("应正确解析出所有角色类型")
        void getRole_ShouldReturnCorrectRole() {
            // 测试三种角色
            assertThat(jwtUtil.getRoleFromToken(jwtUtil.generateToken(1L, "u1", "PRODUCER")))
                    .isEqualTo("PRODUCER");
            assertThat(jwtUtil.getRoleFromToken(jwtUtil.generateToken(2L, "u2", "DISPOSER")))
                    .isEqualTo("DISPOSER");
            assertThat(jwtUtil.getRoleFromToken(jwtUtil.generateToken(3L, "u3", "ADMIN")))
                    .isEqualTo("ADMIN");
        }
    }

    @Nested
    @DisplayName("validateToken 验证 Token")
    class ValidateTokenTests {

        @Test
        @DisplayName("有效 Token 应通过验证")
        void validateToken_ValidToken_ShouldReturnTrue() {
            String token = jwtUtil.generateToken(1L, "user", "PRODUCER");

            assertThat(jwtUtil.validateToken(token)).isTrue();
        }

        @Test
        @DisplayName("null Token 应返回 false")
        void validateToken_NullToken_ShouldReturnFalse() {
            assertThat(jwtUtil.validateToken(null)).isFalse();
        }

        @Test
        @DisplayName("空字符串 Token 应返回 false")
        void validateToken_EmptyToken_ShouldReturnFalse() {
            assertThat(jwtUtil.validateToken("")).isFalse();
        }

        @Test
        @DisplayName("格式错误的 Token 应返回 false")
        void validateToken_MalformedToken_ShouldReturnFalse() {
            assertThat(jwtUtil.validateToken("invalid-token")).isFalse();
        }

        @Test
        @DisplayName("被篡改的 Token 应返回 false")
        void validateToken_TamperedToken_ShouldReturnFalse() {
            String token = jwtUtil.generateToken(1L, "user", "PRODUCER");
            // 篡改 Token 的最后一个字符
            String tamperedToken = token.substring(0, token.length() - 1) + "X";

            assertThat(jwtUtil.validateToken(tamperedToken)).isFalse();
        }

        @Test
        @DisplayName("不同密钥签名的 Token 应返回 false")
        void validateToken_DifferentSecret_ShouldReturnFalse() {
            // 用另一个密钥生成 Token
            JwtUtil otherJwtUtil = new JwtUtil();
            ReflectionTestUtils.setField(otherJwtUtil, "secret", "another-different-secret-key-for-testing-purpose!!");
            ReflectionTestUtils.setField(otherJwtUtil, "expiration", TEST_EXPIRATION);

            String token = otherJwtUtil.generateToken(1L, "user", "PRODUCER");

            // 当前 jwtUtil 使用不同密钥，验证应失败
            assertThat(jwtUtil.validateToken(token)).isFalse();
        }
    }
}
