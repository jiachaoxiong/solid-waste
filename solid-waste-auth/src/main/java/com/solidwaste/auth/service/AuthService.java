package com.solidwaste.auth.service;

import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;

/**
 * 认证服务接口 —— 定义用户认证相关的核心业务方法
 * <p>
 * 提供登录、注册和获取当前用户信息三个核心功能。
 * 登录包含频率限制保护，注册自动完成用户创建和 Token 签发。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态</b>：三个方法都不依赖服务端会话，任何一次调用所需的信息全部来自入参，
 *       因此实现类可以安全地作为单例 Bean 被并发调用，也天然支持多实例部署。</li>
 *   <li><b>唯一实现</b>：生产环境只有 {@link com.solidwaste.auth.service.impl.AuthServiceImpl}
 *       一个实现；抽出接口是为了便于 Controller 层与单元测试使用 Mockito 打桩
 *       （见 {@code AuthServiceImplTest}），<b>不是</b>为了支持多套实现切换。</li>
 *   <li><b>异常约定</b>：本接口的方法签名上<b>不声明</b> {@code throws}，
 *       所有可预期的失败都以 {@link com.solidwaste.common.BusinessException}（运行时异常）抛出，
 *       由全局异常处理器统一转成响应体中的 {@code code} 与文案。
 *       因此调用方<b>不应该</b>用 try-catch 吞掉它，否则错误码会丢失。</li>
 *   <li><b>身份来源</b>：需要"我是谁"时只能由 Token 解析得到，方法签名中<b>刻意不提供</b>
 *       接收 userId 的入口，从源头杜绝客户端传参冒充他人。</li>
 * </ul>
 * <p>
 * <b>注意</b>：本接口不保证"调用即安全"以外的任何副作用语义 ——
 * 例如 {@link #login} 会因失败而修改 Redis 中的限流计数，
 * 这类副作用没有写进返回值，压测/重放时需注意计数会被累加。
 *
 * @author solid-waste
 */
public interface AuthService {

    /**
     * 用户登录 —— 验证用户名和密码，生成 JWT Token
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>本方法会<b>先查限流再查库</b>：处于锁定状态时不会访问数据库，
     *       因此"锁定期内连续攻击"不会给数据库造成压力。</li>
     *   <li>失败时（用户不存在或密码错误）会累加限流计数，成功时清除计数；
     *       账号被禁用属于"凭据正确但状态不允许"，<b>不计入</b>失败次数。</li>
     *   <li>限流依赖 Redis，Redis 不可用时按"不限制"降级（fail-open）而非拒绝登录，
     *       这是可用性优先的取舍，会在日志中留下 error 记录。</li>
     * </ul>
     *
     * @param loginDTO 登录请求参数（用户名、密码），不可为 null；字段已由 {@code @Valid} 保证非空
     * @return 登录结果（Token + 用户基本信息），Token 为不含 "Bearer " 前缀的裸 JWT
     * @throws com.solidwaste.common.BusinessException 用户名或密码错误、账号被禁用、登录频率过高
     */
    LoginResultVO login(LoginDTO loginDTO);

    /**
     * 用户注册 —— 创建用户账号并自动登录
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>角色受白名单限制，只允许 PRODUCER / DISPOSER；传入其它值（含 ADMIN）一律拒绝，
     *       这是防止未认证用户自助提权的关键约束，<b>不要</b>为了"方便建管理员"而放开。</li>
     *   <li>注册<b>不创建</b>企业记录，返回结果中的 {@code enterpriseId} 恒为 null。</li>
     *   <li>整个过程在一个事务内完成；但"用户名唯一性"是应用层先查后插，
     *       并发下仍可能重复，最终需依赖数据库唯一索引兜底。</li>
     *   <li>注册即签发 Token（注册即登录），前端无需再调 {@link #login}。</li>
     * </ul>
     *
     * @param registerDTO 注册请求参数（用户名、密码、手机号、角色、企业名称），不可为 null
     * @return 注册结果（Token + 用户基本信息），{@code enterpriseId} 为 null
     * @throws com.solidwaste.common.BusinessException 角色不合法（code=400）、用户名已存在
     */
    LoginResultVO register(RegisterDTO registerDTO);

    /**
     * 获取当前登录用户信息 —— 从 Token 中解析用户ID并查询最新数据
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>方法签名只接受 Token 字符串，<b>不接受</b> userId 参数：身份必须以 Token 为准，
     *       否则任何登录用户传入他人 id 即可读取他人资料（越权 / IDOR）。</li>
     *   <li>Token 同时接受带 {@code "Bearer "} 前缀与不带前缀两种形式，服务实现会自动剥离前缀；
     *       但前缀必须是<b>恰好一个大写 B 加一个空格</b>的 {@code "Bearer "}。</li>
     *   <li>返回值是<b>重新查库</b>得到的最新数据，而不是 Token 内的快照。</li>
     *   <li>未校验账号是否被禁用：只查存在性，因此被禁用的用户仍能用旧 Token 调通本方法。</li>
     * </ul>
     *
     * @param token Authorization 请求头中的 Bearer Token，可为带前缀形式；不可为 null
     * @return 用户基本信息（Token 字段回传的是已剥离前缀的裸 JWT）
     * @throws com.solidwaste.common.BusinessException Token 对应的用户不存在（code=401）
     * @throws io.jsonwebtoken.JwtException Token 格式非法、签名错误或已过期（由 JwtUtil 抛出，未在此转成业务异常）
     */
    LoginResultVO getCurrentUser(String token);
}
