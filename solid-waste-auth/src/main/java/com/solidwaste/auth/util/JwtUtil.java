package com.solidwaste.auth.util;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具类 —— 负责 JWT Token 的生成、解析和验证
 * <p>
 * Token 结构（基于 JJWT 库）：
 * <ul>
 *   <li><b>Header</b>：签名算法 HS256</li>
 *   <li><b>Payload（Claims）</b>：
 *     <ul>
 *       <li>sub —— 用户ID（主题）</li>
 *       <li>username —— 用户名</li>
 *       <li>role —— 用户角色</li>
 *       <li>iat —— 签发时间</li>
 *       <li>exp —— 过期时间</li>
 *     </ul>
 *   </li>
 *   <li><b>Signature</b>：使用 HMAC-SHA256 对 Header + Payload 签名</li>
 * </ul>
 * <p>
 * 密钥和过期时间从配置文件（application.yml）中注入：
 * <pre>
 * jwt:
 *   secret: your-secret-key-min-256-bits
 *   expiration: 86400000  # 24小时（毫秒）
 * </pre>
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态、无注销</b>：Token 一旦签发，在过期前始终有效；服务端不保存 Token，
 *       因此<b>无法主动作废</b>（改密码、禁用账号、退出登录都不会使已签发的 Token 失效）。
 *       需要即时失效时必须另加黑名单或版本号机制。</li>
 *   <li><b>签名 ≠ 加密</b>：JWT 的 Payload 只是 Base64URL 编码，任何人拿到 Token 都能解出
 *       username / role。因此 Claims 中<b>不得</b>放置密码、手机号、身份证等敏感信息。</li>
 *   <li><b>密钥强度是硬约束</b>：HS256 要求密钥不少于 256 位（32 字节），否则
 *       {@code Keys.hmacShaKeyFor} 会抛 {@code WeakKeyException}。注意这个校验发生在<b>运行时</b>
 *       （每次签名/验签都会调用 {@link #getKey()}），配置错误不会在启动阶段暴露，
 *       而是在第一次登录时才炸 —— 更换密钥后务必实测一次登录。</li>
 *   <li><b>多实例前提</b>：所有实例必须使用<b>同一份</b> secret，否则会出现"在 A 实例登录、
 *       到 B 实例却 401"的现象；同时各节点需保证时钟同步（NTP），
 *       因为过期判定完全依据本地时间，未配置时钟偏移容忍（clock skew）。</li>
 *   <li><b>线程安全</b>：本类只持有配置注入的不可变字段，{@link #getKey()} 每次返回新对象、
 *       不共享可变状态，作为单例 Bean 并发调用是安全的。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@link #getKey()} <b>没有缓存</b> SecretKey，每次签名/验签都会重新构造一次；
 * 单次请求内过滤器会解析 Token 多次（校验、取 userId、取 role），
 * 属于可接受的固定开销，若将来引入 Redis 批量校验需重新评估。
 *
 * @author solid-waste
 */
@Component
public class JwtUtil {

    /**
     * JWT 签名密钥 —— 从配置文件注入，至少需要 256 位（32 字节）
     * <p>
     * 环境差异：dev profile 提供的是带默认值的弱口令，prod profile 使用
     * {@code ${JWT_SECRET}} 且<b>无默认值</b> —— 未注入时应用会因占位符无法解析而启动失败，
     * 这是刻意设计的"启动即失败"保护，避免用弱密钥裸奔上线。
     */
    @Value("${jwt.secret}")
    private String secret;

    /**
     * Token 过期时间（毫秒） —— 从配置文件注入，默认 24 小时
     * <p>
     * 注意单位为<b>毫秒</b>且配置在公共的 application.yml 中（86400000）。
     * 该值同时决定了"账号被禁用后仍可继续访问"的时间窗口，调大需谨慎。
     */
    @Value("${jwt.expiration}")
    private long expiration;

    /**
     * 获取 HMAC-SHA256 签名密钥
     * <p>
     * 使用 JJWT 的 Keys.hmacShaKeyFor 方法将字符串密钥转换为 HMAC 密钥对象
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>每次调用都会<b>新建</b> SecretKey 对象（未做缓存），换取实现上的无状态与线程安全。</li>
     *   <li>密钥按 UTF-8 编码为字节；若其中含中文等多字节字符，
     *       实际字节数会大于字符数，判断"是否够 32 字节"时要按字节数而非字符数。</li>
     *   <li>密钥长度不足 32 字节时抛 {@code WeakKeyException}；它继承自 {@code JwtException}，
     *       因此登录签发时会直接冒泡成 500，而验签路径上会被 {@link #validateToken} 吞掉并返回 false，
     *       表现为"所有请求都提示登录已过期"—— 看到这个现象要优先检查 secret 是否配错。</li>
     * </ul>
     *
     * @return 用于签名与验签的 SecretKey 对象，非 null
     * @throws io.jsonwebtoken.security.WeakKeyException 密钥长度不足 HS256 要求的最小位数（JwtException 的子类）
     */
    private SecretKey getKey() {
        // 密钥来自配置，必须与所有实例保持一致，否则跨实例验签会失败
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 生成 JWT Token
     * <p>
     * 将用户ID、用户名、角色写入 Token 的 Claims 中，并设置签发时间和过期时间
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>Token 中<b>只有</b> userId / username / role 三项信息，
     *       不含 enterpriseId、手机号等；需要更完整的用户信息必须回查数据库
     *       （{@code getCurrentUser} 正是这么做的）。</li>
     *   <li>{@code role} 会被 {@code JwtAuthenticationFilter} 原样拼上 {@code ROLE_} 前缀作为权限，
     *       因此传 null 或空串会生成一个没有任何角色的 Token，请求将被 Security 拒绝。</li>
     *   <li>过期时间是"签发时刻 + expiration"的绝对时间戳，前端无法通过刷新延长；
     *       过期后只能重新登录。</li>
     * </ul>
     *
     * @param userId   用户ID（作为 Token 的主题 sub），不可为 null，否则 sub 会变成字符串 "null"
     * @param username 用户名，可为 null（仅影响 Token 内信息，不影响验签）
     * @param role     用户角色（PRODUCER / DISPOSER / ADMIN），可为 null 但会导致无权限
     * @return 签发的 JWT Token 字符串（格式：header.payload.signature），不含 "Bearer " 前缀
     * @throws io.jsonwebtoken.security.WeakKeyException 密钥长度不足 256 位
     */
    public String generateToken(Long userId, String username, String role) {
        Date now = new Date();
        // 过期时刻 = 当前时刻 + 配置的毫秒数，属于绝对时间，写死在 Token 里
        Date expiryDate = new Date(now.getTime() + expiration);
        return Jwts.builder()
                .subject(String.valueOf(userId))   // 主题：用户ID
                .claim("username", username)       // 自定义声明：用户名
                .claim("role", role)               // 自定义声明：角色
                .issuedAt(now)                     // 签发时间
                .expiration(expiryDate)             // 过期时间
                .signWith(getKey())                // HMAC-SHA256 签名
                .compact();                        // 构建为字符串
    }

    /**
     * 从 Token 中获取用户ID
     * <p>
     * <b>注意</b>：本方法<b>不返回 null</b> —— 用户ID是签发时强制写入的主题，
     * 缺少主题或不合法都会抛异常。因此调用方拿到的 Long 可以直接使用，
     * 但必须自行处理下面的异常，否则会变成 500。
     *
     * @param token JWT Token 字符串，不可为 null 或空白
     * @return 用户ID，非 null
     * @throws JwtException Token 无效或已过期
     * @throws IllegalArgumentException token 为 null 或空字符串
     * @throws NumberFormatException Token 的 sub 不是数字（例如被其它系统签发的 Token 误用）
     */
    public Long getUserIdFromToken(String token) {
        // sub 在写入时被转成了字符串，这里需要转回 Long
        Claims claims = parseToken(token);
        return Long.valueOf(claims.getSubject());
    }

    /**
     * 从 Token 中获取用户角色
     * <p>
     * <b>注意</b>：{@code role} 是自定义 Claim，Token 中不存在该字段时返回 <b>null</b>，
     * 调用方若直接用它拼接权限会得到 {@code ROLE_null}；
     * {@code JwtAuthenticationFilter} 未对此做判空，历史 Token 或手工构造的合法签名 Token
     * 都可能踩到这一点。
     *
     * @param token JWT Token 字符串，不可为 null 或空白
     * @return 用户角色（PRODUCER / DISPOSER / ADMIN），Token 中缺失该声明时返回 null
     * @throws JwtException Token 无效或已过期
     * @throws IllegalArgumentException token 为 null 或空字符串
     */
    public String getRoleFromToken(String token) {
        Claims claims = parseToken(token);
        return claims.get("role", String.class);
    }

    /**
     * 验证 Token 是否有效
     * <p>
     * 验证内容包括：签名是否正确、Token 是否过期、格式是否合法
     * <p>
     * <b>注意（这是最容易被误解的方法）</b>
     * <ul>
     *   <li>它<b>只验证 Token 自身的密码学有效性</b>，<b>不</b>校验用户是否仍存在、
     *       是否被禁用、角色是否变更过 —— 这些都必须另查数据库。</li>
     *   <li>返回 false 时<b>不区分</b>原因（过期、签名错误、格式非法一律为 false），
     *       因此上层只能统一提示"登录已过期，请重新登录"，无法据此做差异化处理。</li>
     *   <li>异常被吞掉是有意为之：把异常转成布尔值可让过滤器保持简单；
     *       代价是<b>不会记录任何日志</b>，排障时若怀疑 Token 问题需要临时加日志。</li>
     *   <li>通过本方法后再次调用 {@link #getUserIdFromToken} / {@link #getRoleFromToken}
     *       会<b>重复解析</b>同一 Token（共三次），存在冗余开销。</li>
     * </ul>
     *
     * @param token JWT Token 字符串，可为 null（为 null 时返回 false，不抛异常）
     * @return true-有效，false-无效（签名错误、过期、格式不合法等）
     */
    public boolean validateToken(String token) {
        try {
            parseToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            // 签名错误、Token过期、格式不合法等异常均视为无效
            // 刻意不打印日志：验签失败是常态（Token 过期），逐条记录会淹没日志
            return false;
        }
    }

    /**
     * 解析 Token 并获取 Claims
     * <p>
     * 使用 JJWT 的解析器验证签名并提取 Payload 中的声明信息
     * <p>
     * <b>注意</b>：本方法把"验签 + 取内容"合为一步，返回的是<b>可信</b>的 Claims
     * （签名已被验证）。请勿绕过它直接用 Base64 解码 Token 内容 —— 那样得到的字段可被任意伪造。
     *
     * @param token JWT Token 字符串，不可为 null 或空白
     * @return Token 中包含的声明信息，非 null
     * @throws JwtException 签名验证失败、Token 过期（ExpiredJwtException）、结构被篡改等
     * @throws IllegalArgumentException token 为 null 或空字符串
     */
    private Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(getKey())    // 设置签名验证密钥
                .build()
                .parseSignedClaims(token) // 解析并验证签名
                .getPayload();            // 获取 Payload 中的 Claims
    }
}
