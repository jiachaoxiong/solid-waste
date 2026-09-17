package com.solidwaste.common;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

/**
 * 统一API响应结果封装 —— 所有接口返回此格式，保证前端处理的一致性
 * <p>
 * 响应格式：
 * <pre>
 * {
 *   "code": 200,          // 状态码：200-成功，400-参数错误，401-未授权，500-服务器错误
 *   "message": "操作成功", // 提示信息
 *   "data": { ... }       // 响应数据（可为 null）
 * }
 * </pre>
 * <p>
 * 提供静态工厂方法快速构建常用响应：
 * <ul>
 *   <li>{@link #ok(Object)} —— 操作成功（code=200）</li>
 *   <li>{@link #fail(String)} —— 操作失败（code=500）</li>
 *   <li>{@link #unauthorized(String)} —— 未授权（code=401）</li>
 *   <li>{@link #badRequest(String)} —— 参数错误（code=400）</li>
 * </ul>
 *
 * @param <T> 响应数据的类型
 * @author solid-waste
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Result<T> {

    /** 状态码 —— 200 表示成功，其他值表示各种错误类型 */
    private int code;

    /** 响应消息 —— 用于前端展示的提示文本 */
    private String message;

    /** 响应数据 —— 业务数据，错误时为 null */
    private T data;

    /**
     * 操作成功（默认消息）
     *
     * @param data 响应数据
     * @param <T>  数据类型
     * @return 成功的响应结果
     */
    public static <T> Result<T> ok(T data) {
        return new Result<>(200, "操作成功", data);
    }

    /**
     * 操作成功（自定义消息）
     *
     * @param message 自定义成功提示
     * @param data    响应数据
     * @param <T>     数据类型
     * @return 成功的响应结果
     */
    public static <T> Result<T> ok(String message, T data) {
        return new Result<>(200, message, data);
    }

    /**
     * 操作失败（默认错误码 500）
     *
     * @param message 错误提示信息
     * @param <T>     数据类型
     * @return 失败的响应结果
     */
    public static <T> Result<T> fail(String message) {
        return new Result<>(500, message, null);
    }

    /**
     * 操作失败（自定义错误码）
     *
     * @param code    自定义错误码
     * @param message 错误提示信息
     * @param <T>     数据类型
     * @return 失败的响应结果
     */
    public static <T> Result<T> fail(int code, String message) {
        return new Result<>(code, message, null);
    }

    /**
     * 未授权（401）
     *
     * @param message 提示信息（如"请先登录"）
     * @param <T>     数据类型
     * @return 未授权的响应结果
     */
    public static <T> Result<T> unauthorized(String message) {
        return new Result<>(401, message, null);
    }

    /**
     * 参数错误（400）
     *
     * @param message 参数校验失败的提示信息
     * @param <T>     数据类型
     * @return 参数错误的响应结果
     */
    public static <T> Result<T> badRequest(String message) {
        return new Result<>(400, message, null);
    }
}
