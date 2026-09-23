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
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>{@code code} 是<b>业务码</b>，位于响应体中；它<b>不决定</b> HTTP 状态码。
 *       正常路径下接口一律返回 HTTP 200，前端必须判断 {@code code} 而不是靠 HTTP 状态。
 *       唯一的例外是 {@link GlobalExceptionHandler} 中标注了 {@code @ResponseStatus} 的处理器。</li>
 *   <li>{@code message} 会直接展示给用户，不要写入 SQL、堆栈或内部标识。</li>
 *   <li>{@code data} 在失败时为 null，成功时也可能为 null（如删除类接口），
 *       前端取值前需判空。</li>
 *   <li>实例通过三个静态工厂创建，字段可变是为了兼容 Jackson 序列化/反序列化；
 *       不要在业务代码里长期持有并修改同一个 Result 对象（它天然不是线程安全的）。</li>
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
     * <p>
     * 注意：{@code data} 允许为 null（例如删除成功无需回传数据），
     * 若前端对 null 敏感，请改用 {@link #ok(String, Object)} 明确携带数据。
     *
     * @param data 响应数据，可为 null
     * @param <T>  数据类型
     * @return 成功的响应结果（code=200，message="操作成功"）
     */
    public static <T> Result<T> ok(T data) {
        return new Result<>(200, "操作成功", data);
    }

    /**
     * 操作成功（自定义消息）
     * <p>
     * 需要向用户提示动作结果时使用（如"下架成功，该固废不再对外展示"）。
     *
     * @param message 自定义成功提示，不可为 null
     * @param data    响应数据，可为 null
     * @param <T>     数据类型
     * @return 成功的响应结果（code=200）
     */
    public static <T> Result<T> ok(String message, T data) {
        return new Result<>(200, message, data);
    }

    /**
     * 操作失败（默认错误码 500）
     * <p>
     * 注意：此处返回的 HTTP 状态仍是 200，失败信息只体现在响应体的 {@code code} 字段；
     * 前端若用 HTTP 拦截器统一报错，需要额外读取该字段。
     *
     * @param message 错误提示信息，不可为 null
     * @param <T>     数据类型
     * @return 失败的响应结果（code=500，data=null）
     */
    public static <T> Result<T> fail(String message) {
        return new Result<>(500, message, null);
    }

    /**
     * 操作失败（自定义错误码）
     * <p>
     * 用于返回 401/403/404/405/429 等具备明确语义的业务码，便于前端分类处理。
     *
     * @param code    自定义错误码，非 HTTP 状态码
     * @param message 错误提示信息，不可为 null
     * @param <T>     数据类型
     * @return 失败的响应结果（data=null）
     */
    public static <T> Result<T> fail(int code, String message) {
        return new Result<>(code, message, null);
    }

    /**
     * 未授权（401）
     * <p>
     * 通常在缺少或携带无效 Token 时返回，前端约定收到该码即跳转登录页。
     *
     * @param message 提示信息（如"请先登录"），不可为 null
     * @param <T>     数据类型
     * @return 未授权的响应结果（code=401，data=null）
     */
    public static <T> Result<T> unauthorized(String message) {
        return new Result<>(401, message, null);
    }

    /**
     * 参数错误（400）
     * <p>
     * 供参数校验失败的场景使用，消息应说明<b>期望什么</b>（如"分页大小需在 1~100 之间"），
     * 而不是仅回显原始入参，以免产生反射型内容风险。
     *
     * @param message 参数校验失败的提示信息，不可为 null
     * @param <T>     数据类型
     * @return 参数错误的响应结果（code=400，data=null）
     */
    public static <T> Result<T> badRequest(String message) {
        return new Result<>(400, message, null);
    }
}
