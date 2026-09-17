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
 *
 * @author solid-waste
 */
@Component
public class JwtUtil {

    /**
     * JWT 签名密钥 —— 从配置文件注入，至少需要 256 位（32 字节）
     */
    @Value("${jwt.secret}")
    private String secret;

    /**
     * Token 过期时间（毫秒） —— 从配置文件注入，默认 24 小时
     */
    @Value("${jwt.expiration}")
    private long expiration;

    /**
     * 获取 HMAC-SHA256 签名密钥
     * <p>
     * 使用 JJWT 的 Keys.hmacShaKeyFor 方法将字符串密钥转换为 HMAC 密钥对象
     *
     * @return 用于签名的 SecretKey 对象
     */
    private SecretKey getKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 生成 JWT Token
     * <p>
     * 将用户ID、用户名、角色写入 Token 的 Claims 中，并设置签发时间和过期时间
     *
     * @param userId   用户ID（作为 Token 的主题 sub）
     * @param username 用户名
     * @param role     用户角色
     * @return 签发的 JWT Token 字符串（格式：header.payload.signature）
     */
    public String generateToken(Long userId, String username, String role) {
        Date now = new Date();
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
     *
     * @param token JWT Token 字符串
     * @return 用户ID
     * @throws JwtException Token 无效或已过期
     */
    public Long getUserIdFromToken(String token) {
        Claims claims = parseToken(token);
        return Long.valueOf(claims.getSubject());
    }

    /**
     * 从 Token 中获取用户角色
     *
     * @param token JWT Token 字符串
     * @return 用户角色（PRODUCER / DISPOSER / ADMIN）
     * @throws JwtException Token 无效或已过期
     */
    public String getRoleFromToken(String token) {
        Claims claims = parseToken(token);
        return claims.get("role", String.class);
    }

    /**
     * 验证 Token 是否有效
     * <p>
     * 验证内容包括：签名是否正确、Token 是否过期、格式是否合法
     *
     * @param token JWT Token 字符串
     * @return true-有效，false-无效（签名错误、过期、格式不合法等）
     */
    public boolean validateToken(String token) {
        try {
            parseToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            // 签名错误、Token过期、格式不合法等异常均视为无效
            return false;
        }
    }

    /**
     * 解析 Token 并获取 Claims
     * <p>
     * 使用 JJWT 的解析器验证签名并提取 Payload 中的声明信息
     *
     * @param token JWT Token 字符串
     * @return Token 中包含的声明信息
     * @throws JwtException 签名验证失败、Token 过期等
     */
    private Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(getKey())    // 设置签名验证密钥
                .build()
                .parseSignedClaims(token) // 解析并验证签名
                .getPayload();            // 获取 Payload 中的 Claims
    }
}
