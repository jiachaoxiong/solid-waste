package com.solidwaste.common.util;

import com.solidwaste.common.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 当前登录用户工具类 —— 统一从 Spring Security 上下文获取「调用方是谁」
 * <p>
 * <b>为什么必须用它：</b>接口层绝不能把「我是谁」当作请求参数接收。
 * 由客户端传入 userId / producerId / disposerId 会让任何已登录用户通过改参数
 * 读写他人的企业资料、固废、订单（越权访问 / IDOR）。
 * 身份的唯一可信来源是 JWT —— {@code JwtAuthenticationFilter} 校验通过后会把
 * userId 写入 SecurityContext 的 principal，本类负责读取它。
 * <p>
 * principal 约定：{@code JwtAuthenticationFilter} 写入的是 userId 的字符串形式，
 * 权限为 {@code ROLE_<角色>}。
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>身份保存在 {@code SecurityContextHolder} 的 <b>ThreadLocal</b> 中，只在<b>当前请求线程</b>可见。
 *       一旦切到 {@code @Async}、线程池、{@code CompletableFuture} 或定时任务线程，
 *       这些方法会返回 null / 抛 401，需要在提交任务前先把 userId 取出来当参数传下去。</li>
 *   <li>Web 请求结束后 Spring Security 会清理 ThreadLocal，不要尝试把身份缓存到静态字段里"复用"。</li>
 *   <li>取身份一律用本类，<b>不要</b>把 userId 作为请求参数接收 —— 否则任何登录用户改个参数就能
 *       操作他人数据（越权 / IDOR）。</li>
 *   <li>本类是 {@code final} 且构造器私有，不可实例化、不可继承，符合工具类约定。</li>
 * </ul>
 *
 * @author solid-waste
 */
public final class CurrentUserUtil {

    /** 角色权限前缀 —— Spring Security 约定 */
    private static final String ROLE_PREFIX = "ROLE_";

    /** 管理员角色名 */
    public static final String ROLE_ADMIN = "ADMIN";

    /**
     * 私有构造器 —— 工具类禁止实例化，防止被误用为对象成员
     */
    private CurrentUserUtil() {
    }

    /**
     * 获取当前登录用户ID，未登录时抛出 401 业务异常
     * <p>
     * 用于<b>必须登录</b>的接口。相比返回 null 再让调用方判空，直接抛异常能让漏判的空指针
     * 变成明确的 401 提示。
     * <p>
     * <b>注意</b>：抛出的 {@link BusinessException} 由全局异常处理器转成响应体 code=401，
     * HTTP 状态仍是 200，前端需按业务码判断登录态。
     *
     * @return 当前登录用户ID，非 null
     * @throws BusinessException 未登录或登录态无效（code=401）
     */
    public static Long getUserId() {
        Long userId = getUserIdOrNull();
        // 未登录时统一抛 401，避免调用方拿到 null 后触发难以定位的空指针
        if (userId == null) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        return userId;
    }

    /**
     * 获取当前登录用户ID，未登录时返回 null
     * <p>
     * 用于公开接口（如匿名 AI 对话）：这类接口不强制登录，
     * 但一旦携带有效 Token 就应当使用 Token 中的身份，而不是客户端传参。
     * <p>
     * <b>注意</b>：本方法<b>不会抛异常</b>，匿名调用返回 null 是正常路径而非错误，
     * 因此返回 null 时不要直接用于 SQL 条件，需先做判空分支。
     *
     * @return 当前登录用户ID，未登录返回 null
     */
    public static Long getUserIdOrNull() {
        // SecurityContextHolder 基于 ThreadLocal，拿到的是当前请求线程的上下文
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal == null) {
            return null;
        }
        try {
            // 过滤器写入的是 userId 的字符串形式，此处统一转成 Long 供业务使用
            return Long.valueOf(String.valueOf(principal));
        } catch (NumberFormatException e) {
            // 匿名用户（anonymousUser）等非数字 principal
            // 属于"未登录"的正常情形，因此返回 null 而非抛出异常
            return null;
        }
    }

    /**
     * 获取当前登录用户角色（不含 ROLE_ 前缀），未登录返回 null
     * <p>
     * <b>注意</b>：只返回<b>第一个</b>带 {@code ROLE_} 前缀的权限。用户若被授予多角色，
     * 结果取决于权限集合的迭代顺序（{@code HashSet} 顺序不保证稳定），
     * 因此不要用它做"是否拥有某权限"的判断 —— 那种场景应当使用 Spring Security 的
     * {@code hasRole(...)} 表达式或遍历全部 {@code getAuthorities()}。
     *
     * @return PRODUCER / DISPOSER / ADMIN，未登录返回 null
     */
    public static String getRoleOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return null;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String value = authority.getAuthority();
            // Spring Security 约定角色权限以 ROLE_ 为前缀，对外统一去掉该前缀
            if (value != null && value.startsWith(ROLE_PREFIX)) {
                return value.substring(ROLE_PREFIX.length());
            }
        }
        // 没有任何 ROLE_ 前缀的权限（如匿名用户）视为无角色
        return null;
    }

    /**
     * 当前登录用户是否为管理员
     * <p>
     * 等价于 {@code "ADMIN".equals(getRoleOrNull())}，未登录时返回 false。
     * <p>
     * <b>注意</b>：本方法只做角色字符串判断，<b>不</b>校验数据归属。管理员跨企业操作数据时，
     * 仍需在业务层显式放行，避免把"管理员"当成万能通行证。
     *
     * @return true-管理员；未登录或非管理员返回 false
     */
    public static boolean isAdmin() {
        // 常量在前比较，天然规避 getRoleOrNull() 返回 null 的空指针风险
        return ROLE_ADMIN.equals(getRoleOrNull());
    }
}
