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
 *
 * @author solid-waste
 */
public final class CurrentUserUtil {

    /** 角色权限前缀 —— Spring Security 约定 */
    private static final String ROLE_PREFIX = "ROLE_";

    /** 管理员角色名 */
    public static final String ROLE_ADMIN = "ADMIN";

    private CurrentUserUtil() {
    }

    /**
     * 获取当前登录用户ID，未登录时抛出 401 业务异常
     *
     * @return 当前登录用户ID
     * @throws BusinessException 未登录或登录态无效（code=401）
     */
    public static Long getUserId() {
        Long userId = getUserIdOrNull();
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
     *
     * @return 当前登录用户ID，未登录返回 null
     */
    public static Long getUserIdOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(principal));
        } catch (NumberFormatException e) {
            // 匿名用户（anonymousUser）等非数字 principal
            return null;
        }
    }

    /**
     * 获取当前登录用户角色（不含 ROLE_ 前缀），未登录返回 null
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
            if (value != null && value.startsWith(ROLE_PREFIX)) {
                return value.substring(ROLE_PREFIX.length());
            }
        }
        return null;
    }

    /**
     * 当前登录用户是否为管理员
     *
     * @return true-管理员
     */
    public static boolean isAdmin() {
        return ROLE_ADMIN.equals(getRoleOrNull());
    }
}
