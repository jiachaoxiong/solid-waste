package com.solidwaste.common;

/**
 * 限流异常 —— 请求触发频率限制时抛出。
 * <p>
 * 由 {@link GlobalExceptionHandler} 映射为 HTTP <b>429 Too Many Requests</b>，
 * 与业务异常（HTTP 200 + 业务 code）区分开，便于网关/前端按状态码做退避重试。
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>继承 {@link RuntimeException}，与 {@link BusinessException} 不同，它<b>不携带业务码</b>：
 *       "已限流"这一语义完全由 HTTP 状态码 429 表达。</li>
 *   <li>抛出点通常是限流拦截器或业务调用 {@code RedisRateLimiter#tryAcquire} 返回 -1 之后；
 *       <b>不要</b>在过滤器链中直接抛出，那里没有 {@code @RestControllerAdvice} 兜底，
 *       异常会直接冒泡成 500，应在 Controller / Service 层抛出。</li>
 *   <li>消息会返回给前端，应写成可读提示（如"操作过于频繁，请稍后再试"），
 *       不要暴露限流阈值、剩余时间等可用于探测的内部信息。</li>
 * </ul>
 *
 * @author solid-waste
 */
public class RateLimitExceededException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 构造限流异常
     * <p>
     * 未提供无参构造与 cause 构造：限流是<b>可预期的业务结果</b>，不需要携带底层原因，
     * 排查限流问题应查看限流器的日志而不是异常堆栈。
     *
     * @param message 提示信息，直接返回给前端，不可为 null 且不应包含阈值等内部细节
     */
    public RateLimitExceededException(String message) {
        super(message);
    }
}
