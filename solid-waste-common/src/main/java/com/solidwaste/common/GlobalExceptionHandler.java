package com.solidwaste.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理器 —— 使用 @RestControllerAdvice 统一拦截 Controller 层抛出的异常
 * <p>
 * 处理的异常类型：
 * <ul>
 *   <li>{@link BusinessException} —— 业务异常，返回对应的错误码和消息</li>
 *   <li>{@link BindException} —— 参数校验异常（@Valid 校验失败），返回 400 状态码</li>
 *   <li>{@link MethodArgumentTypeMismatchException} —— 参数类型不匹配（如 ID 传了非数字），400</li>
 *   <li>{@link HttpMessageNotReadableException} —— 请求体无法解析（JSON 格式错误），400</li>
 *   <li>{@link MissingServletRequestParameterException} —— 缺少必需参数，400</li>
 *   <li>{@link HttpRequestMethodNotSupportedException} —— 请求方法不支持，405</li>
 *   <li>{@link NoResourceFoundException} —— 接口/资源不存在，404</li>
 *   <li>{@link AccessDeniedException} —— 方法级权限不足（@PreAuthorize 拒绝），403</li>
 *   <li>{@link Exception} —— 未预期的系统异常，返回 500 状态码，记录错误日志</li>
 * </ul>
 * <p>
 * 所有异常统一封装为 {@link Result} 对象返回，保证前端收到的响应格式一致。
 * <p>
 * 补充 4xx 分类的意义：缺少这些处理器时，客户端过错（如把 ID 写成 {@code /api/waste/abc}）会
 * 被兜底处理器归为 500「服务器内部错误」，既误导排查方向，又会污染服务端错误率指标。
 *
 * @author solid-waste
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 处理业务异常 —— 返回业务层自定义的错误码和提示信息
     *
     * @param e 业务异常对象
     * @return 包含错误码和消息的统一响应
     */
    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusinessException(BusinessException e) {
        log.warn("业务异常: {}", e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    /**
     * 处理参数校验异常 —— 当 @Valid 注解的请求参数校验失败时触发
     * 提取第一个校验失败的错误信息返回给前端
     *
     * @param e 参数绑定异常对象
     * @return 包含校验错误信息的 400 响应
     */
    @ExceptionHandler(BindException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleBindException(BindException e) {
        // 提取第一个校验失败的错误信息，避免暴露过多内部细节
        String msg = e.getBindingResult().getAllErrors().stream()
                .findFirst()
                .map(err -> err.getDefaultMessage())
                .orElse("参数校验失败");
        return Result.badRequest(msg);
    }

    /**
     * 处理请求参数类型不匹配 —— 例如路径变量声明为 Long，客户端却传入了非数字字符串
     *
     * @param e 类型不匹配异常
     * @return 400 响应
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("请求参数类型不匹配: name={}, value={}", e.getName(), e.getValue());
        return Result.badRequest(String.format("参数「%s」的取值不合法", e.getName()));
    }

    /**
     * 处理请求体解析失败 —— 例如 JSON 语法错误，或字段类型与 DTO 不匹配
     *
     * @param e 请求体不可读异常
     * @return 400 响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleMessageNotReadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败: {}", e.getMessage());
        return Result.badRequest("请求体格式不正确，请检查 JSON 语法与字段类型");
    }

    /**
     * 处理缺少必需请求参数
     *
     * @param e 参数缺失异常
     * @return 400 响应
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleMissingParameter(MissingServletRequestParameterException e) {
        log.warn("缺少必需的请求参数: {}", e.getParameterName());
        return Result.badRequest(String.format("缺少必需的参数「%s」", e.getParameterName()));
    }

    /**
     * 处理请求方法不支持 —— 例如对只接受 POST 的接口发起 GET
     *
     * @param e 方法不支持异常
     * @return 405 响应
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Result<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持: method={}, supported={}", e.getMethod(), e.getSupportedHttpMethods());
        return Result.fail(405, String.format("请求方法 %s 不被支持", e.getMethod()));
    }

    /**
     * 处理接口/静态资源路径不存在
     *
     * @param e 资源未找到异常
     * @return 404 响应
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleNoResourceFound(NoResourceFoundException e) {
        log.warn("请求路径不存在: {}", e.getResourcePath());
        return Result.fail(404, "请求的接口或资源不存在");
    }

    /**
     * 处理方法级权限不足 —— {@code @PreAuthorize} 拒绝访问时抛出。
     * <p>
     * <b>为什么必须显式处理</b>：URL 级规则拦下的越权发生在过滤器链内，由 Spring Security 的
     * ExceptionTranslationFilter 转成 403；而方法级安全抛出的 AccessDeniedException 发生在
     * DispatcherServlet 内部，会<b>先被本类的兜底 {@code @ExceptionHandler(Exception.class)} 截获</b>，
     * 从而错误地返回 500「服务器内部错误」，异常再也到不了 Security 的翻译器。
     * 实测确认：禁用 URL 规则后越权访问返回 500 而非 403，故补上此处理器。
     *
     * @param e 访问被拒绝异常
     * @return 403 响应
     */
    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> handleAccessDenied(AccessDeniedException e) {
        log.warn("权限不足，拒绝访问: {}", e.getMessage());
        return Result.fail(403, "权限不足，无法访问该资源");
    }

    /**
     * 处理限流异常 —— 触发频率限制时返回 429
     *
     * @param e 限流异常
     * @return 429 响应
     */
    @ExceptionHandler(RateLimitExceededException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public Result<Void> handleRateLimitExceeded(RateLimitExceededException e) {
        log.warn("触发限流: {}", e.getMessage());
        return Result.fail(429, e.getMessage());
    }

    /**
     * 处理所有未预期的系统异常 —— 兜底处理器
     * 记录完整错误日志，向前端返回通用的错误提示，不暴露内部错误细节
     *
     * @param e 异常对象
     * @return 包含通用错误信息的 500 响应
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e) {
        log.error("系统异常", e);
        return Result.fail("服务器内部错误，请联系管理员");
    }
}
