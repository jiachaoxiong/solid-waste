package com.solidwaste.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理器 —— 使用 @RestControllerAdvice 统一拦截 Controller 层抛出的异常
 * <p>
 * 处理的异常类型：
 * <ul>
 *   <li>{@link BusinessException} —— 业务异常，返回对应的错误码和消息</li>
 *   <li>{@link BindException} —— 参数校验异常（@Valid 校验失败），返回 400 状态码</li>
 *   <li>{@link Exception} —— 未预期的系统异常，返回 500 状态码，记录错误日志</li>
 * </ul>
 * <p>
 * 所有异常统一封装为 {@link Result} 对象返回，保证前端收到的响应格式一致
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
