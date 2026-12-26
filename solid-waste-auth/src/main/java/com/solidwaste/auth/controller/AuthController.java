package com.solidwaste.auth.controller;

import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.common.RateLimitExceededException;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.ClientIpResolver;
import com.solidwaste.common.util.RedisRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

/**
 * 认证控制器 —— 提供用户登录、注册和获取当前用户信息的 REST API
 * <p>
 * 接口列表：
 * <ul>
 *   <li>POST /api/auth/login —— 用户登录，返回 JWT Token</li>
 *   <li>POST /api/auth/register —— 用户注册，自动返回 JWT Token（注册即登录）</li>
 *   <li>GET /api/auth/current —— 获取当前登录用户信息</li>
 * </ul>
 * <p>
 * 所有接口在 {@link SecurityConfig} 中已配置为无需认证即可访问
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态会话</b>：控制器本身<b>不持有任何登录状态</b> —— 既不写 HttpSession，也不维护服务端会话表，
 *       身份完全由客户端在 {@code Authorization} 头中携带的 JWT 承载。
 *       因此同一账号在多浏览器、多实例间互不影响，服务端可以随时水平扩容而无需会话共享。</li>
 *   <li><b>白名单机制</b>：本类路径前缀 {@code /api/auth/**} 定义在
 *       {@link com.solidwaste.common.constant.SecurityWhitelist#PUBLIC_PATHS} 中，
 *       由 JwtAuthenticationFilter（决定是否跳过 Token 校验）与 SecurityConfig（授权规则）两处共同引用。
 *       注意放行的是<b>整个前缀</b>：{@code /api/auth/current} 同样不会被过滤器拦截，
 *       它的登录态校验由方法内部自行完成（见 {@link #currentUser}）。</li>
 *   <li><b>密码不落明文</b>：注册时由服务层使用 BCrypt 单向哈希后存储，本层只做参数透传与响应包装。</li>
 *   <li><b>不接收调用方身份</b>：任何接口都不把 userId 作为请求参数，需要身份时只能从 JWT 解析，
 *       避免"改个参数即可冒充他人"的越权（IDOR）问题。</li>
 *   <li><b>IP 维度限流在本层，不在服务层</b>：只有控制器能拿到客户端 IP。
 *       服务层的 {@code LoginRateLimiter} 按<b>用户名</b>限流，管不住「对大量账号各试一两次」的
 *       分布式撞库；本层补上按 IP 的限流，与之形成互补（详见 {@link #login}）。</li>
 * </ul>
 * <p>
 * <b>注意</b>：本层只做「参数校验 → 调用服务 → 包装统一响应」三件事，<b>不写业务判断</b>。
 * 登录限流、账号禁用、角色白名单等规则全部在 {@link com.solidwaste.auth.service.AuthService}
 * 的实现中，排查问题应往下层看。
 * <p>
 * <b>注意</b>：服务层抛出的业务异常由 {@link com.solidwaste.common.GlobalExceptionHandler} 统一转换，
 * HTTP 状态固定为 200，真实错误码在响应体 {@code code} 字段（如 401/400）中；
 * 前端拦截器必须同时判断 HTTP 状态与业务码，只判断前者会把"未授权"当成"成功"。
 * <p>
 * <b>唯一例外</b>：本层的 IP 限流抛 {@link RateLimitExceededException}，由全局处理器映射为
 * <b>HTTP 429</b>（而非 200 + 业务码）—— 429 是可重试语义，网关与前端可据此退避。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    /**
     * 认证业务服务 —— 由 {@code @RequiredArgsConstructor} 通过构造器注入的 final 依赖
     * <p>
     * 声明为 {@code final} 是刻意的：一是保证 Bean 一旦创建依赖不可变（线程安全），
     * 二是让"忘记注入"在编译期就暴露，而不是运行期出现空指针。
     */
    private final AuthService authService;

    /**
     * 基于 Redis 的固定窗口限流器 —— 提供按 IP 的限流能力
     * <p>
     * 计数在 Redis 中，多实例共享；Redis 故障时 fail-open 放行并记 error 日志，
     * 因此不能假设「限流一定生效」。
     */
    private final RedisRateLimiter rateLimiter;

    /**
     * 客户端 IP 解析器 —— 限流维度的唯一可信来源
     * <p>
     * 默认不信任任何客户端可控的代理头，避免攻击者伪造 {@code X-Forwarded-For}
     * 换取新限流 key。
     */
    private final ClientIpResolver clientIpResolver;

    /**
     * 单 IP 登录尝试上限（每分钟）
     * <p>
     * 取 20 是「够一个办公室/校园网出口下的多个真实用户正常登录，又能挡住撞库脚本」的折中：
     * 服务层按用户名的限流是 5 分钟 5 次，那个维度管不住「对 1000 个账号各试 1 次」的分布式撞库，
     * 而撞库的成本极低（每个 IP 每分钟 20 次，一天就是近 3 万次尝试）。
     * <p>
     * 注意阈值是<b>写死在代码里</b>的，调整需要重新编译 —— 与 {@code AiController} 的匿名限流一致。
     */
    private static final int LOGIN_IP_LIMIT = 20;

    /**
     * 单 IP 注册上限（每分钟）
     * <p>
     * 取 5：正常用户不会在一分钟内连续注册多个账号，而这个阈值能挡住批量注册脚本
     * （每个账号都要写库 + 一次 BCrypt 哈希，是真实的 CPU 与存储开销）。
     */
    private static final int REGISTER_IP_LIMIT = 5;

    /** 限流窗口 —— 固定窗口，存在临界突刺（窗口首尾各打满可放过约两倍配额），用于防刷足够 */
    private static final Duration RATE_LIMIT_WINDOW = Duration.ofMinutes(1);

    /** 登录限流 key 前缀 —— 与服务层按用户名的 {@code login:fail:} 键空间隔离，互不干扰 */
    private static final String LOGIN_IP_KEY_PREFIX = "rate:auth:login:";

    /** 注册限流 key 前缀 */
    private static final String REGISTER_IP_KEY_PREFIX = "rate:auth:register:";

    /**
     * 用户登录接口
     * <p>
     * 验证用户名和密码，成功则返回 JWT Token 和用户基本信息。
     * 包含登录频率限制，防止暴力破解。
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>无论"用户名不存在"还是"密码错误"，返回的提示文案<b>完全一致</b>（"用户名或密码错误"），
     *       这是有意为之：否则攻击者可依据报错差异枚举出系统中已存在的用户名。</li>
     *   <li>限流是<b>两个维度</b>，缺一不可：
     *       ① <b>按 IP</b>（本层，每分钟 {@value #LOGIN_IP_LIMIT} 次）—— 挡住分布式撞库，
     *       即「对大量账号各试一两次」，这种攻击完全绕得过按用户名的限流；
     *       ② <b>按用户名</b>（服务层，5 分钟内失败 5 次锁 15 分钟）—— 挡住针对单账号的暴力破解。
     *       只做其中一个都会留下明显缺口。</li>
     *   <li>按 IP 的限流<b>不区分成败</b>（成功也计数）：它防的是「尝试频率」，
     *       而成功登录本身也该被计入。</li>
     *   <li>账号被禁用（{@code status = 0}）时即使密码正确也一律拒绝登录，且<b>不计入</b>失败次数。</li>
     *   <li>登录成功会立即清除该用户名的失败计数与锁定标记（服务层负责）。</li>
     * </ul>
     *
     * @param loginDTO    登录请求参数（包含用户名和密码，通过 @Valid 校验非空）
     * @param httpRequest 原始 HTTP 请求，仅用于取客户端 IP 做限流
     * @return 包含 JWT Token、用户ID、用户名、角色、企业ID 的响应
     * @throws com.solidwaste.common.BusinessException 登录频率过高（仍在锁定期）、用户名或密码错误、账号已被禁用
     * @throws RateLimitExceededException 该 IP 在 1 分钟内超过 {@value #LOGIN_IP_LIMIT} 次登录尝试（HTTP 429）
     */
    @PostMapping("/login")
    public Result<LoginResultVO> login(@Valid @RequestBody LoginDTO loginDTO,
                                       HttpServletRequest httpRequest) {
        // 按 IP 的限流必须放在最前面：被限流的请求连 BCrypt 都不该跑（它是 CPU 敏感操作）
        enforceIpRateLimit(httpRequest, LOGIN_IP_KEY_PREFIX, LOGIN_IP_LIMIT, "登录尝试过于频繁，请稍后再试");

        // 限流检查、密码比对、禁用检查等业务规则全部下沉到服务层，控制层保持"薄"
        LoginResultVO result = authService.login(loginDTO);
        // 统一响应体：code=200，message 供前端直接弹出提示
        return Result.ok("登录成功", result);
    }

    /**
     * 按客户端 IP 执行固定窗口限流
     * <p>
     * <b>为什么放在控制器而不是服务层</b>：只有控制器能拿到 {@code HttpServletRequest}，
     * 而 IP 属于「接口防护」维度而非业务规则 —— 与 {@code AiController} 的匿名限流同一取舍。
     * <p>
     * <b>可用性取舍</b>：{@link RedisRateLimiter} 在 Redis 故障时 fail-open 放行，
     * 因此本方法<b>不能</b>被当作「一定生效的防线」，它只是把攻击成本抬高。
     *
     * @param request HTTP 请求，用于解析客户端 IP
     * @param prefix  限流 key 前缀（区分登录与注册两个独立计数器）
     * @param limit   窗口内允许的最大次数
     * @param message 超限时的提示文案 —— 刻意<b>不含</b>阈值与剩余时间，避免被用来探测限流策略
     * @throws RateLimitExceededException 已超限时抛出，由全局处理器映射为 HTTP 429
     */
    private void enforceIpRateLimit(HttpServletRequest request, String prefix, int limit, String message) {
        String clientIp = clientIpResolver.resolve(request);
        if (rateLimiter.tryAcquire(prefix + clientIp, limit, RATE_LIMIT_WINDOW) < 0) {
            throw new RateLimitExceededException(message);
        }
    }

    /**
     * 用户注册接口
     * <p>
     * 校验用户名唯一性，对密码进行 BCrypt 加密后存储，注册成功自动返回 JWT Token。
     * 注册需要提供用户名、密码、手机号、角色和企业名称。
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>本接口<b>未认证即可访问</b>，因此角色不能直接采信客户端传值：
     *       服务层用白名单把角色限定为 PRODUCER / DISPOSER，
     *       传入 ADMIN 等其它值会被拒绝（{@code code=400}），防止"注册即管理员"的提权。</li>
     *   <li>服务层会先 {@code trim().toUpperCase()} 归一化角色，因此 Binder 层的大小写不敏感，
     *       但 {@code role} 字段本身仍是必填。</li>
     *   <li>本接口是<b>注册即登录</b>：响应中直接携带 Token，前端无需再调用登录接口。</li>
     *   <li>{@code enterpriseName} 由 DTO 要求必填，但当前实现<b>不会</b>据此创建企业记录，
     *       返回的 {@code enterpriseId} 恒为 null —— 企业资料需要在对应企业端另行完善。</li>
     * </ul>
     *
     * @param registerDTO 注册请求参数（通过 @Valid 校验各字段合法性）
     * @param httpRequest 原始 HTTP 请求，仅用于取客户端 IP 做限流
     * @return 包含 JWT Token 和用户基本信息的响应
     * @throws com.solidwaste.common.BusinessException 角色不在自助注册白名单内（code=400）、用户名已存在、密码强度不足
     * @throws RateLimitExceededException 该 IP 在 1 分钟内超过 {@value #REGISTER_IP_LIMIT} 次注册（HTTP 429）
     */
    @PostMapping("/register")
    public Result<LoginResultVO> register(@Valid @RequestBody RegisterDTO registerDTO,
                                          HttpServletRequest httpRequest) {
        // 注册限流放最前：被限流的请求不该消耗 BCrypt 与数据库写入
        enforceIpRateLimit(httpRequest, REGISTER_IP_KEY_PREFIX, REGISTER_IP_LIMIT, "注册过于频繁，请稍后再试");

        // 密码加密、用户名唯一性校验、角色白名单均在服务层完成；此处只做透传
        LoginResultVO result = authService.register(registerDTO);
        return Result.ok("注册成功", result);
    }

    /**
     * 获取当前登录用户信息
     * <p>
     * 从请求头 Authorization 中提取 Bearer Token，解析后返回用户信息。
     * 用于前端页面刷新时恢复用户状态。
     * <p>
     * <b>注意</b>（本接口是全模块最容易被误判的地方）
     * <ul>
     *   <li>路径落在白名单 {@code /api/auth/**} 内，<b>过滤器不会拦截它</b>，
     *       因此"Token 缺失/无效"不会由 JwtAuthenticationFilter 返回 401，
     *       而是由服务层解析时抛异常 —— 无效 Token 抛出的是 JJWT 的 JwtException，
     *       会被全局兜底处理器归为 {@code 500}，而非 401。</li>
     *   <li>{@code @RequestHeader("Authorization")} 未声明 {@code required = false}，
     *       请求完全不带头时 Spring 抛 MissingRequestHeaderException，
     *       同样没有专属处理器，最终表现为 500。前端务必保证带头上送。</li>
     *   <li>返回值以数据库中的<b>最新</b>用户信息为准（重新查库，而非回显 Token 内的快照），
     *       所以改过用户名/角色后无需重新登录即可看到新值；但 Token 中旧的角色仍会被过滤器使用。</li>
     *   <li>响应中的 {@code token} 是<b>去掉 "Bearer " 前缀</b>后的裸 JWT，与请求头的格式不同，
     *       前端若要回存需自行补前缀。</li>
     * </ul>
     *
     * @param token Authorization 请求头中的 Bearer Token
     * @return 包含用户基本信息的响应
     * @throws com.solidwaste.common.BusinessException Token 解析出的用户已不存在（code=401）
     */
    @GetMapping("/current")
    public Result<LoginResultVO> currentUser(@RequestHeader("Authorization") String token) {
        // 由服务层完成前缀剥离、签名校验与查库，控制层不接触 Token 内容
        LoginResultVO result = authService.getCurrentUser(token);
        return Result.ok(result);
    }
}
