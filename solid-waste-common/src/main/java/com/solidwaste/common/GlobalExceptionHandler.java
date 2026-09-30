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
import org.springframework.web.multipart.MaxUploadSizeExceededException;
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
 *   <li>{@link MaxUploadSizeExceededException} —— 上传文件超过 multipart 上限，413</li>
 *   <li>{@link Exception} —— 未预期的系统异常，返回 500 状态码，记录错误日志</li>
 * </ul>
 * <p>
 * 所有异常统一封装为 {@link Result} 对象返回，保证前端收到的响应格式一致。
 * <p>
 * 补充 4xx 分类的意义：缺少这些处理器时，客户端过错（如把 ID 写成 {@code /api/waste/abc}）会
 * 被兜底处理器归为 500「服务器内部错误」，既误导排查方向，又会污染服务端错误率指标。
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li><b>HTTP 状态码并不统一</b>：只有显式标注 {@code @ResponseStatus} 的处理器才会改写
 *       HTTP 状态（400/403/404/405/429/500），而 {@link BusinessException} 的处理器<b>没有</b>标注，
 *       因此业务异常一律以 HTTP 200 + 响应体 {@code code} 返回。写前端拦截器时必须同时判断两者。</li>
 *   <li>Spring 会挑选<b>最匹配</b>的处理器（继承关系越近优先级越高），因此具体异常的处理器
 *       一定优先于兜底的 {@code Exception}；新增处理器时不要把父类异常也一并声明进去，
 *       否则会把子类异常"抢"走，导致状态码退化。</li>
 *   <li>处理器的返回值是 <b>响应体</b>而非视图名，这是因为类上标注了 {@code @RestControllerAdvice}
 *       （等价于 {@code @ControllerAdvice} + {@code @ResponseBody}）。</li>
 *   <li>兜底处理器只向客户端返回通用文案，<b>完整堆栈只进日志</b> ——
 *       避免把表名、SQL、内部路径等通过报错泄露出去。</li>
 *   <li>本处理器只能捕获 Controller 层（DispatcherServlet 内）抛出的异常；
 *       过滤器 / 拦截器中抛出的异常不经过这里，需另行处理。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 处理业务异常 —— 返回业务层自定义的错误码和提示信息
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>本处理器<b>刻意不标注</b> {@code @ResponseStatus}：业务异常属于"调用方可预期的结果"，
     *       统一以 HTTP 200 返回，真实错误码放在响应体 {@code code} 中。</li>
     *   <li>使用 {@code warn} 而非 {@code error} 记录：业务异常是正常流程的一部分，
     *       记成 error 会让错误率告警产生大量噪声。</li>
     *   <li>不打印堆栈，只输出消息 —— 定位问题靠消息与业务上下文即可。</li>
     * </ul>
     *
     * @param e 业务异常对象，其 {@code getCode()} 决定响应体错误码
     * @return 包含错误码和消息的统一响应（HTTP 200）
     */
    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusinessException(BusinessException e) {
        // 只记录消息，避免业务异常刷满错误日志
        log.warn("业务异常: {}", e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    /**
     * 处理参数校验异常 —— 当 @Valid 注解的请求参数校验失败时触发
     * 提取第一个校验失败的错误信息返回给前端
     * <p>
     * <b>注意</b>：只取第一条错误是有意为之 —— 一次返回全部字段的校验失败信息会暴露 DTO 结构，
     * 且前端表单通常也只能同时高亮一处；代价是用户需要"改一个、报一个"地反复提交。
     *
     * @param e 参数绑定异常对象，其 {@code BindingResult} 中保存全部校验错误
     * @return 包含校验错误信息的 400 响应
     */
    @ExceptionHandler(BindException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleBindException(BindException e) {
        // 提取第一个校验失败的错误信息，避免暴露过多内部细节
        // getDefaultMessage() 取的是注解上写的 message 文案；若注解未写 message 则回落到默认英文提示
        String msg = e.getBindingResult().getAllErrors().stream()
                .findFirst()
                .map(err -> err.getDefaultMessage())
                .orElse("参数校验失败");
        return Result.badRequest(msg);
    }

    /**
     * 处理请求参数类型不匹配 —— 例如路径变量声明为 Long，客户端却传入了非数字字符串
     * <p>
     * <b>注意</b>：日志中记录 {@code name} 与 {@code value} 便于排查，但响应文案里<b>不回显</b>
     * 原始取值，防止把用户输入拼回响应体造成反射型内容风险。
     *
     * @param e 类型不匹配异常，{@code getName()} 为参数名、{@code getValue()} 为非法取值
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
     * <p>
     * <b>注意</b>：原始异常消息可能包含类名与字段路径（内部结构信息），因此只写日志、
     * 响应中仅给出通用提示。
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
     * <p>
     * <b>注意</b>：参数名回显是安全的（它来自服务端的方法签名，而不是用户输入），
     * 且能显著降低联调成本。
     *
     * @param e 参数缺失异常，{@code getParameterName()} 为缺失的参数名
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
     * <p>
     * <b>注意</b>：{@code @ResponseStatus} 已设为 405，但这里仍用
     * {@code Result.fail(405, ...)} 让响应体中的业务码与 HTTP 状态保持一致，
     * 避免前端"看状态码是 405、看 body 是 500"的错乱。
     *
     * @param e 方法不支持异常，{@code getSupportedHttpMethods()} 列出该路径允许的方法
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
     * <p>
     * <b>注意</b>：Spring Boot 3 中未匹配到处理器抛的是 {@code NoResourceFoundException}
     * 而不是旧版的 {@code NoHandlerFoundException}，因此必须单独处理，
     * 否则拼错 URL 会得到 500。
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
     * <p>
     * <b>注意</b>：这里的 {@code e.getMessage()} 可能包含 SpEL 表达式原文或方法名，
     * 因此只写日志、不拼进响应文案。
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
     * <p>
     * <b>注意</b>：429 是<b>可重试</b>语义，网关与前端据此做退避；因此不要把它与其他
     * 业务错误混用。响应中未携带 {@code Retry-After} 头，客户端需自行采用指数退避。
     *
     * @param e 限流异常，消息通常为"操作过于频繁，请稍后再试"
     * @return 429 响应
     */
    @ExceptionHandler(RateLimitExceededException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public Result<Void> handleRateLimitExceeded(RateLimitExceededException e) {
        log.warn("触发限流: {}", e.getMessage());
        return Result.fail(429, e.getMessage());
    }

    /**
     * 处理上传文件超限 —— 返回 413，并告知真实上限
     * <p>
     * <b>为什么需要它</b>：没有这个处理器时，上传超限会落到兜底的
     * {@link #handleException(Exception)} 分支，用户看到的是「服务器内部错误」，
     * 完全指不出"文件太大"这一原因（实测：前端提示 20MB、Spring 默认 1MB，
     * 于是几乎任何真实 PDF 都会撞上这个 500）。
     * <p>
     * <b>上限取自异常本身</b>（{@code getMaxUploadSize()}）而不是写死文案：
     * 上限由 {@code spring.servlet.multipart.max-file-size} 决定，写死数字会在改配置后失真。
     *
     * @param e 上传超限异常，携带本次生效的字节上限（无法确定时为 -1）
     * @return 413 响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public Result<Void> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e) {
        long maxBytes = e.getMaxUploadSize();
        String limit = maxBytes > 0 ? "，单文件上限 " + (maxBytes / (1024 * 1024)) + "MB" : "";
        // 只记数值不记文件名：超限请求可能来自匿名入口，日志不宜引入用户可控内容
        log.warn("上传文件超过大小上限: maxUploadSize={}", maxBytes);
        return Result.fail(413, "文件过大，上传失败" + limit);
    }

    /**
     * 处理所有未预期的系统异常 —— 兜底处理器
     * 记录完整错误日志，向前端返回通用的错误提示，不暴露内部错误细节
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>这是最后一道防线，只有前面没有更具体处理器时才会命中。新增异常类型时<b>务必</b>
     *       补一个专属处理器，否则状态码会一律退化成 500。</li>
     *   <li>务必保留 {@code log.error(..., e)} 的第二个参数（异常对象），
     *       否则日志里只有一行消息而<b>没有堆栈</b>，线上问题将无从定位。</li>
     *   <li>响应文案固定为通用提示，不拼接 {@code e.getMessage()}，防止内部信息泄露。</li>
     * </ul>
     *
     * @param e 异常对象，具体类型未知，可能为 NPE、SQL 异常、超时等
     * @return 包含通用错误信息的 500 响应
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e) {
        // 传入异常对象本身，确保完整堆栈落盘，这是线上排查的唯一线索
        log.error("系统异常", e);
        return Result.fail("服务器内部错误，请联系管理员");
    }
}
