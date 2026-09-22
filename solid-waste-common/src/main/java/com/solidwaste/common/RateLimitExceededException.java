package com.solidwaste.common;

/**
 * 限流异常 —— 请求触发频率限制时抛出。
 * <p>
 * 由 {@link GlobalExceptionHandler} 映射为 HTTP <b>429 Too Many Requests</b>，
 * 与业务异常（HTTP 200 + 业务 code）区分开，便于网关/前端按状态码做退避重试。
 *
 * @author solid-waste
 */
public class RateLimitExceededException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RateLimitExceededException(String message) {
        super(message);
    }
}
