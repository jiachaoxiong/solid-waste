package com.solidwaste.auth.controller;

import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.common.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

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
 * </ul>
 * <p>
 * <b>注意</b>：本层只做「参数校验 → 调用服务 → 包装统一响应」三件事，<b>不写业务判断</b>。
 * 登录限流、账号禁用、角色白名单等规则全部在 {@link com.solidwaste.auth.service.AuthService}
 * 的实现中，排查问题应往下层看。
 * <p>
 * <b>注意</b>：服务层抛出的业务异常由 {@link com.solidwaste.common.GlobalExceptionHandler} 统一转换，
 * HTTP 状态固定为 200，真实错误码在响应体 {@code code} 字段（如 401/400）中；
 * 前端拦截器必须同时判断 HTTP 状态与业务码，只判断前者会把"未授权"当成"成功"。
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
     * 用户登录接口
     * <p>
     * 验证用户名和密码，成功则返回 JWT Token 和用户基本信息。
     * 包含登录频率限制，防止暴力破解。
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>无论"用户名不存在"还是"密码错误"，返回的提示文案<b>完全一致</b>（"用户名或密码错误"），
     *       这是有意为之：否则攻击者可依据报错差异枚举出系统中已存在的用户名。</li>
     *   <li>限流按<b>用户名</b>维度计数，与来源 IP 无关 —— 因此攻击者变换用户名即可绕过，
     *       同一用户名在 5 分钟内失败满 5 次会被锁定 15 分钟。</li>
     *   <li>账号被禁用（{@code status = 0}）时即使密码正确也一律拒绝登录，且<b>不计入</b>失败次数。</li>
     *   <li>登录成功会立即清除该用户名的失败计数与锁定标记。</li>
     * </ul>
     *
     * @param loginDTO 登录请求参数（包含用户名和密码，通过 @Valid 校验非空）
     * @return 包含 JWT Token、用户ID、用户名、角色、企业ID 的响应
     * @throws com.solidwaste.common.BusinessException 登录频率过高（仍在锁定期）、用户名或密码错误、账号已被禁用
     */
    @PostMapping("/login")
    public Result<LoginResultVO> login(@Valid @RequestBody LoginDTO loginDTO) {
        // 限流检查、密码比对、禁用检查等业务规则全部下沉到服务层，控制层保持"薄"
        LoginResultVO result = authService.login(loginDTO);
        // 统一响应体：code=200，message 供前端直接弹出提示
        return Result.ok("登录成功", result);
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
     * @return 包含 JWT Token 和用户基本信息的响应
     * @throws com.solidwaste.common.BusinessException 角色不在自助注册白名单内（code=400）、用户名已存在
     */
    @PostMapping("/register")
    public Result<LoginResultVO> register(@Valid @RequestBody RegisterDTO registerDTO) {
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
