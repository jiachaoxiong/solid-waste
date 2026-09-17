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
 *
 * @author solid-waste
 */
@Getter
public class BusinessException extends RuntimeException {

    /**
     * 业务错误码 —— 默认 500，可通过构造方法自定义
     */
    private int code;

    /**
     * 使用默认错误码 500 创建业务异常
     *
     * @param message 错误提示信息
     */
    public BusinessException(String message) {
        super(message);
        this.code = 500;
    }

    /**
     * 使用自定义错误码创建业务异常
     *
     * @param code    业务错误码（如 400-参数错误，401-未授权，403-禁止访问）
     * @param message 错误提示信息
     */
    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }
}
