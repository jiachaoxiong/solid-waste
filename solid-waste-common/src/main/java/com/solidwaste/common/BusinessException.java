package com.solidwaste.common;

import lombok.Getter;

/**
 * 业务异常类 —— 用于在业务逻辑中抛出可预期的异常，由全局异常处理器统一捕获并返回友好响应
 * <p>
 * 使用场景：
 * <ul>
 *   <li>参数校验不通过</li>
 *   <li>业务规则不满足（如用户名已存在、密码错误等）</li>
 *   <li>权限不足</li>
 * </ul>
 * <p>
 * 默认错误码为 500（服务器内部错误），可通过构造方法指定自定义错误码
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>继承 {@link RuntimeException}（非受检异常），业务代码可随时抛出，不需要在方法签名上声明
 *       {@code throws}；但也意味着编译器不会提示调用方处理，必须依赖
 *       {@link GlobalExceptionHandler} 兜底，<b>不要</b>让它在 Filter / 异步线程中逸出。</li>
 *   <li>{@code code} 是<b>业务错误码</b>，不是 HTTP 状态码。全局处理器把它放进响应体的
 *       {@code code} 字段，HTTP 状态仍为 200；只有 401/403 这类特殊场景由调用方另行配合处理。</li>
 *   <li>消息文本（{@code message}）会原样返回给前端展示，因此<b>不得</b>写入堆栈、SQL、
 *       内部路径等敏感信息，应写成面向用户的可读提示（如"该固废信息已被接单"）。</li>
 * </ul>
 * <p>
 * 异常对象会被频繁创建，但 JVM 默认不填充栈轨迹的优化（-XX:-OmitStackTraceInFastThrow）并不覆盖此处，
 * 因此不要把它用在超高频、可预期的分支上当作流程控制手段。
 *
 * @author solid-waste
 */
@Getter
public class BusinessException extends RuntimeException {

    /**
     * 业务错误码 —— 默认 500，可通过构造方法自定义
     * <p>
     * 由 {@code @Getter} 生成 {@code getCode()}，供 {@link GlobalExceptionHandler} 读取。
     * 字段非 final，仅因为要在构造器分支中赋值，创建后不应再修改。
     */
    private int code;

    /**
     * 使用默认错误码 500 创建业务异常
     * <p>
     * 适用于"纯业务规则不满足"的场景（如用户名已存在、订单状态不允许取消）。
     *
     * @param message 错误提示信息，直接返回给前端，不可为 null 且不应包含内部实现细节
     */
    public BusinessException(String message) {
        super(message);
        // 默认 500：语义上等同于"操作未能完成"，与 HTTP 500 无关
        this.code = 500;
    }

    /**
     * 使用自定义错误码创建业务异常
     * <p>
     * 需要区分错误类别（未授权 / 越权 / 参数错误）时使用此构造器，
     * 前端可据此决定是跳转登录页还是仅弹出提示。
     *
     * @param code    业务错误码（如 400-参数错误，401-未授权，403-禁止访问），非 HTTP 状态码
     * @param message 错误提示信息，直接返回给前端，不可为 null
     */
    public BusinessException(int code, String message) {
        super(message);
        // 使用调用方显式传入的错误码，覆盖默认的 500
        this.code = code;
    }
}
