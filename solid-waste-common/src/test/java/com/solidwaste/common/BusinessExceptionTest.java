package com.solidwaste.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 业务异常 BusinessException 单元测试 —— 验证异常的构造和字段
 *
 * @author solid-waste
 */
@DisplayName("业务异常 BusinessException 单元测试")
class BusinessExceptionTest {

    @Test
    @DisplayName("单参构造器默认 code=500")
    void constructorWithMessage_ShouldDefaultCodeTo500() {
        BusinessException ex = new BusinessException("业务处理失败");

        assertThat(ex.getCode()).isEqualTo(500);
        assertThat(ex.getMessage()).isEqualTo("业务处理失败");
    }

    @Test
    @DisplayName("双参构造器应正确设置 code 和 message")
    void constructorWithCodeAndMessage_ShouldSetBoth() {
        BusinessException ex = new BusinessException(400, "参数校验失败");

        assertThat(ex.getCode()).isEqualTo(400);
        assertThat(ex.getMessage()).isEqualTo("参数校验失败");
    }

    @Test
    @DisplayName("应继承 RuntimeException")
    void shouldExtendRuntimeException() {
        BusinessException ex = new BusinessException("测试");

        assertThat(ex).isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("异常可以被 catch 并正确获取 code 和 message")
    void exceptionCanBeCaughtAndInspected() {
        try {
            throw new BusinessException(403, "权限不足");
        } catch (BusinessException ex) {
            assertThat(ex.getCode()).isEqualTo(403);
            assertThat(ex.getMessage()).isEqualTo("权限不足");
        }
    }

    @Test
    @DisplayName("使用 assertThatThrownBy 验证异常抛出")
    void assertThatThrownBy_ShouldCatchException() {
        assertThatThrownBy(() -> {
            throw new BusinessException(401, "未授权");
        })
                .isInstanceOf(BusinessException.class)
                .hasMessage("未授权")
                .extracting("code")
                .isEqualTo(401);
    }
}
