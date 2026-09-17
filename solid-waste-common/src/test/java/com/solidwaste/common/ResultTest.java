package com.solidwaste.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一响应结果单元测试 —— 验证 Result 类的各种工厂方法和字段赋值
 *
 * @author solid-waste
 */
@DisplayName("统一响应结果 Result 单元测试")
class ResultTest {

    @Nested
    @DisplayName("ok 成功响应")
    class OkTests {

        @Test
        @DisplayName("ok(data) 应返回 code=200，默认消息，数据正确")
        void okWithData_ShouldReturnSuccess() {
            String data = "测试数据";

            Result<String> result = Result.ok(data);

            assertThat(result.getCode()).isEqualTo(200);
            assertThat(result.getMessage()).isEqualTo("操作成功");
            assertThat(result.getData()).isEqualTo("测试数据");
        }

        @Test
        @DisplayName("ok(message, data) 应返回 code=200，自定义消息")
        void okWithMessageAndData_ShouldReturnSuccess() {
            Result<Integer> result = Result.ok("自定义成功", 100);

            assertThat(result.getCode()).isEqualTo(200);
            assertThat(result.getMessage()).isEqualTo("自定义成功");
            assertThat(result.getData()).isEqualTo(100);
        }

        @Test
        @DisplayName("ok(null) 应允许 data 为 null")
        void okWithNullData_ShouldAllowNull() {
            Result<Object> result = Result.ok(null);

            assertThat(result.getCode()).isEqualTo(200);
            assertThat(result.getData()).isNull();
        }
    }

    @Nested
    @DisplayName("fail 失败响应")
    class FailTests {

        @Test
        @DisplayName("fail(message) 默认 code=500")
        void failWithMessage_ShouldReturn500() {
            Result<Void> result = Result.fail("操作失败");

            assertThat(result.getCode()).isEqualTo(500);
            assertThat(result.getMessage()).isEqualTo("操作失败");
            assertThat(result.getData()).isNull();
        }

        @Test
        @DisplayName("fail(code, message) 应返回自定义错误码")
        void failWithCodeAndMessage_ShouldReturnCustomCode() {
            Result<Void> result = Result.fail(403, "权限不足");

            assertThat(result.getCode()).isEqualTo(403);
            assertThat(result.getMessage()).isEqualTo("权限不足");
        }
    }

    @Nested
    @DisplayName("unauthorized 未授权响应")
    class UnauthorizedTests {

        @Test
        @DisplayName("应返回 code=401")
        void unauthorized_ShouldReturn401() {
            Result<Void> result = Result.unauthorized("请先登录");

            assertThat(result.getCode()).isEqualTo(401);
            assertThat(result.getMessage()).isEqualTo("请先登录");
            assertThat(result.getData()).isNull();
        }
    }

    @Nested
    @DisplayName("badRequest 参数错误响应")
    class BadRequestTests {

        @Test
        @DisplayName("应返回 code=400")
        void badRequest_ShouldReturn400() {
            Result<Void> result = Result.badRequest("用户名不能为空");

            assertThat(result.getCode()).isEqualTo(400);
            assertThat(result.getMessage()).isEqualTo("用户名不能为空");
            assertThat(result.getData()).isNull();
        }
    }

    @Test
    @DisplayName("无参构造器应创建空对象")
    void noArgsConstructor_ShouldCreateEmptyObject() {
        Result<String> result = new Result<>();

        assertThat(result.getCode()).isEqualTo(0);
        assertThat(result.getMessage()).isNull();
        assertThat(result.getData()).isNull();
    }

    @Test
    @DisplayName("全参构造器应正确赋值所有字段")
    void allArgsConstructor_ShouldSetAllFields() {
        Result<String> result = new Result<>(201, "创建成功", "data");

        assertThat(result.getCode()).isEqualTo(201);
        assertThat(result.getMessage()).isEqualTo("创建成功");
        assertThat(result.getData()).isEqualTo("data");
    }
}
