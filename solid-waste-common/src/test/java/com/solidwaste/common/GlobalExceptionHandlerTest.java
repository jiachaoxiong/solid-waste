package com.solidwaste.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全局异常处理器单元测试 —— 重点验证「客户端过错」是否落到了 4xx，而不是被兜底成 500。
 * <p>
 * 回归背景：缺少这些处理器时，像 {@code /api/waste/abc}（ID 传非数字）这类请求会返回
 * 500「服务器内部错误」，既误导排查方向，又污染服务端错误率指标。
 */
@DisplayName("全局异常处理器 GlobalExceptionHandler 单元测试")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    /** 仅用于构造 MethodParameter 的占位方法 */
    @SuppressWarnings("unused")
    private void placeholder(Long id) {
    }

    private MethodParameter methodParameter() throws NoSuchMethodException {
        Method method = GlobalExceptionHandlerTest.class.getDeclaredMethod("placeholder", Long.class);
        return new MethodParameter(method, 0);
    }

    @Test
    @DisplayName("参数类型不匹配 → 400，且提示包含参数名")
    void shouldReturn400OnTypeMismatch() throws Exception {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "id", methodParameter(), new NumberFormatException("For input string: abc"));

        Result<Void> result = handler.handleTypeMismatch(e);

        assertThat(result.getCode()).isEqualTo(400);
        assertThat(result.getMessage()).contains("id");
    }

    @Test
    @DisplayName("请求体无法解析 → 400")
    void shouldReturn400OnUnreadableBody() {
        // 用非过时的构造器：HttpMessageNotReadableException(String) 自 Spring 5.1 起已废弃，
        // 推荐形式带上 HttpInputMessage（单元测试里没有真实输入流，显式传 null）。
        // 处理器只读取 getMessage()，不会触及该字段。
        Result<Void> result = handler.handleMessageNotReadable(
                new HttpMessageNotReadableException("bad json", (HttpInputMessage) null));

        assertThat(result.getCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("缺少必需参数 → 400，且提示包含参数名")
    void shouldReturn400OnMissingParameter() {
        Result<Void> result = handler.handleMissingParameter(
                new MissingServletRequestParameterException("wasteId", "Long"));

        assertThat(result.getCode()).isEqualTo(400);
        assertThat(result.getMessage()).contains("wasteId");
    }

    @Test
    @DisplayName("请求方法不支持 → 405")
    void shouldReturn405OnMethodNotSupported() {
        Result<Void> result = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE"));

        assertThat(result.getCode()).isEqualTo(405);
        assertThat(result.getMessage()).contains("DELETE");
    }

    @Test
    @DisplayName("路径不存在 → 404")
    void shouldReturn404OnNoResourceFound() {
        Result<Void> result = handler.handleNoResourceFound(
                new NoResourceFoundException(HttpMethod.GET, "/api/not-exist"));

        assertThat(result.getCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("业务异常仍按其自身错误码返回")
    void shouldKeepBusinessExceptionCode() {
        Result<Void> result = handler.handleBusinessException(new BusinessException(403, "无权访问该资源"));

        assertThat(result.getCode()).isEqualTo(403);
        assertThat(result.getMessage()).isEqualTo("无权访问该资源");
    }

    @Test
    @DisplayName("方法级权限不足 → 403（不能被兜底成 500）")
    void shouldReturn403OnAccessDenied() {
        Result<Void> result = handler.handleAccessDenied(new AccessDeniedException("Access Denied"));

        assertThat(result.getCode()).isEqualTo(403);
    }

    @Test
    @DisplayName("未知异常 → 500，且不向前端泄露内部细节")
    void shouldReturn500WithoutLeakingInternals() {
        Result<Void> result = handler.handleException(new IllegalStateException("内部堆栈细节不应外泄"));

        assertThat(result.getCode()).isEqualTo(500);
        assertThat(result.getMessage()).doesNotContain("内部堆栈细节");
    }

    /**
     * 回归背景：知识库上传接口此前没有任何 multipart 上限配置，实际生效的是
     * Spring Boot 默认的 1MB，而前端提示"不超过 20MB"；超限又落到兜底处理器，
     * 用户看到的是「服务器内部错误」，完全指不出"文件太大"。
     */
    @Test
    @DisplayName("上传文件超限 → 413，且提示中包含真实上限")
    void shouldReturn413OnUploadTooLarge() {
        Result<Void> result = handler.handleMaxUploadSizeExceeded(
                new MaxUploadSizeExceededException(20 * 1024 * 1024));

        assertThat(result.getCode()).isEqualTo(413);
        assertThat(result.getMessage()).contains("文件过大").contains("20MB");
    }

    /**
     * 上限未知（Spring 无法确定时传 -1）不能拼出"上限 0MB"这种荒谬提示。
     */
    @Test
    @DisplayName("上传超限但上限未知 → 413，且不出现错误的上限数字")
    void shouldReturn413WithoutMisleadingLimit() {
        Result<Void> result = handler.handleMaxUploadSizeExceeded(new MaxUploadSizeExceededException(-1));

        assertThat(result.getCode()).isEqualTo(413);
        assertThat(result.getMessage()).doesNotContain("MB");
    }
}
