package com.solidwaste.auth.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.auth.dto.LoginDTO;
import com.solidwaste.auth.dto.LoginResultVO;
import com.solidwaste.auth.dto.RegisterDTO;
import com.solidwaste.auth.entity.User;
import com.solidwaste.auth.mapper.UserMapper;
import com.solidwaste.auth.service.AuthService;
import com.solidwaste.auth.service.LoginRateLimiter;
import com.solidwaste.auth.util.JwtUtil;
import com.solidwaste.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

/**
 * 认证服务实现类 —— 负责用户登录、注册、Token 管理等认证相关业务逻辑
 * <p>
 * 核心业务流程：
 * <ul>
 *   <li><b>登录</b>：频率检查 → 查询用户 → 密码验证 → 状态检查 → 签发Token</li>
 *   <li><b>注册</b>：用户名唯一性检查 → 密码加密 → 创建用户 → 签发Token</li>
 *   <li><b>获取当前用户</b>：解析Token → 查询用户 → 返回信息</li>
 * </ul>
 * <p>
 * 安全措施：
 * <ul>
 *   <li>密码使用 BCrypt 加密存储，不可逆</li>
 *   <li>登录失败有频率限制，防止暴力破解</li>
 *   <li>账号禁用后无法登录</li>
 * </ul>
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态会话</b>：本类不在服务端保存任何登录态，认证结果全部体现为 JWT。
 *       因此本类被声明为 Spring 单例 Bean 且<b>不持有可变状态</b>（唯一的实例字段都是不可变依赖），
 *       并发调用是安全的；请勿在此新增用于缓存用户或登录态的实例字段。</li>
 *   <li><b>密码加密</b>：使用 BCrypt（自适应哈希，内置随机盐、可调强度）。
 *       同一个明文每次 {@code encode} 的结果都不同，因此<b>只能</b>用
 *       {@code passwordEncoder.matches(明文, 密文)} 比对，不能做字符串相等判断，
 *       也不能对密文再做一次哈希。</li>
 *   <li><b>限流窗口与阈值</b>：按<b>用户名</b>维度统计，5 分钟窗口内失败满 5 次即锁定 15 分钟，
 *       登录成功立即清零（规则实现见 {@link LoginRateLimiter}，计数存放于 Redis，跨实例共享）。</li>
 *   <li><b>角色白名单机制</b>：见 {@link #SELF_REGISTER_ALLOWED_ROLES} ——
 *       这是阻止"注册即管理员"提权的唯一防线。</li>
 *   <li><b>身份只认 Token</b>：本类不接受调用方传入的 userId 作为身份（{@code getCurrentUser} 也只收 Token），
 *       避免越权访问。</li>
 * </ul>
 * <p>
 * <b>注意（已知取舍，改动前请先确认影响）</b>
 * <ul>
 *   <li>{@link #passwordEncoder} 是<b>直接 new 出来的独立实例</b>，而不是注入
 *       {@code SecurityConfig#passwordEncoder()} 那个 Bean。两者当前算法与强度一致，
 *       密文可以互通；但若将来把 SecurityConfig 的 strength 调大，本类<b>不会</b>跟着变，
 *       届时新老密文仍能互相校验（BCrypt 强度写在密文里），但"降级到低强度"的假设就不成立了。</li>
 *   <li>注册时 {@code registerDTO.enterpriseName} <b>未被使用</b>，也不会创建企业记录，
 *       返回值的 {@code enterpriseId} 恒为 null。</li>
 *   <li>{@link #login} 中的 {@code user.getStatus() == 0} 会对包装类型自动拆箱，
 *       {@code status} 为 null 时抛 {@code NullPointerException}（表现为 500 而非友好提示）。</li>
 *   <li>{@link #getCurrentUser} <b>不校验账号是否被禁用</b>，也不捕获 Token 解析异常，
 *       非法 Token 会以 500 返回。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    /**
     * 允许自助注册的角色白名单
     * <p>
     * 注册接口（/api/auth/register）对未认证用户开放，因此<b>绝不能</b>接受客户端传入的任意角色，
     * 否则任何人不登录即可注册成 ADMIN 从而获得后台全部权限（未授权提权）。
     * ADMIN 账号只能由后台/运维脚本创建。
     * <p>
     * 注意：{@code Set.of(...)} 生成的是<b>不可变集合</b>，向其 {@code add} 会抛
     * {@code UnsupportedOperationException}；同时它不接受 null 元素。
     * 白名单是<b>精确匹配</b>（区分大小写），所以比较前必须先做 trim + 转大写归一化。
     */
    private static final Set<String> SELF_REGISTER_ALLOWED_ROLES = Set.of("PRODUCER", "DISPOSER");

    /**
     * 用户数据访问层 —— 操作 t_user 表
     * <p>
     * 由 {@code @RequiredArgsConstructor} 通过构造器注入；声明为 final 保证依赖不可变。
     */
    private final UserMapper userMapper;

    /**
     * JWT 工具类 —— 用于生成和解析 Token
     * <p>
     * 本类只用它做两件事：登录/注册后 {@code generateToken} 签发，
     * 以及 {@code getCurrentUser} 中从 Token 解析 userId；令牌的校验发生在过滤器里。
     */
    private final JwtUtil jwtUtil;

    /**
     * 登录频率限制器 —— 防止暴力破解
     * <p>
     * 底层是 Redis 计数，多实例共享；Redis 故障时按"不限制"降级（fail-open），
     * 因此本类的登录流程不能依赖"限流一定生效"这一假设。
     */
    private final LoginRateLimiter rateLimiter;

    /**
     * 密码加密器 —— 使用 BCrypt 算法进行单向哈希，不可逆
     * <p>
     * 注意这是<b>本类自己 new 的实例</b>，不是从 Spring 容器注入的
     * （{@code SecurityConfig} 中也定义了一个同类型的 Bean，两者互不影响）。
     * BCrypt 无状态、线程安全，因此这样写没有并发问题；
     * 默认强度 10（2^10 轮），单次哈希约几十毫秒 —— 这正是它抗暴力破解的原因，
     * 但也意味着登录接口本身是 CPU 敏感操作，压测时需留意。
     */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 归一化限流 key —— 消除「同一个账号记在多个计数键上」的放大漏洞
     * <p>
     * <b>为什么必须归一化</b>：{@code LoginRateLimiter} 按传入字符串<b>原样</b>拼 Redis key，
     * 不 trim、不转大小写；而用户表查询走 MySQL 默认排序规则（<b>不区分大小写</b>）。
     * 于是 {@code Admin}、{@code admin}、{@code " admin "} 命中<b>同一个账号</b>
     * 却记在<b>三个</b>计数键上 —— 攻击者只要变换大小写或加空格，
     * 就能把「5 分钟内 5 次」放大成数倍可尝试次数。
     * <p>
     * 归一化后与数据库的匹配语义一致：MySQL 默认排序规则会忽略首尾空格
     * （PAD SPACE 语义）且不区分大小写，因此这里 trim + 转小写不会造成
     * 「归一化后误伤不同账号」的问题。
     * <p>
     * <b>注意</b>：归一化只用于<b>限流维度</b>，查库仍用原始用户名
     * （{@code loginDTO.getUsername()}）—— 避免改变现有的登录匹配行为。
     *
     * @param username 原始用户名，可为 null
     * @return 归一化后的限流 key；输入为 null 时返回空串（限流器会拼成固定 key，
     *         即所有 null 调用方共用一个计数键，不会 NPE）
     */
    private String normalizeRateLimitKey(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 用户登录 —— 验证用户名和密码，签发 JWT Token
     * <p>
     * 执行步骤：
     * <ol>
     *   <li>频率限制检查 —— 防止同一账号被暴力破解</li>
     *   <li>查询用户 —— 按用户名查找</li>
     *   <li>密码验证 —— 使用 BCrypt 比对待验证密码与存储的密文</li>
     *   <li>状态检查 —— 确认账号未被禁用</li>
     *   <li>签发Token —— 生成包含用户ID、用户名、角色的 JWT</li>
     * </ol>
     * <p>
     * <b>注意（顺序是有意设计的，不要调整）</b>
     * <ul>
     *   <li>限流检查放在<b>查库之前</b>：处于锁定期时直接拒绝，既省去一次数据库往返，
     *       也让暴力破解在锁定期间完全打不到数据库。</li>
     *   <li>"用户不存在"与"密码错误"共用<b>同一条提示</b>并<b>同样累加失败计数</b>，
     *       避免攻击者通过报错差异或计数差异枚举出系统内已存在的用户名。</li>
     *   <li>账号禁用检查放在密码校验<b>之后</b>：只有先证明"凭据正确"才告知"账号被禁用"，
     *       否则任何人都能凭错误密码探知某账号是否存在且被禁用。
     *       相应地，禁用分支<b>不记录</b>失败次数（凭据本身没错）。</li>
     *   <li>登录成功必须调用 {@code clearAttempts}，否则历史失败计数会残留到窗口结束，
     *       导致用户正常使用中突然被锁定。</li>
     * </ul>
     * <p>
     * <b>注意（易踩坑处）</b>：{@code user.getStatus() == 0} 会对 {@code Integer} 自动拆箱，
     * 若该列历史数据为 NULL 将抛 {@code NullPointerException}，最终以 500 返回。
     * 另外本方法<b>未</b>校验角色是否合法，只要账号存在且密码正确就签发 Token。
     *
     * @param loginDTO 登录请求参数（用户名、密码），不可为 null；字段非空由 {@code @Valid} 保证
     * @return 包含 Token 和用户信息的登录结果，Token 为不含 "Bearer " 前缀的裸 JWT
     * @throws BusinessException 登录频率过高（仍在 15 分钟锁定期）、用户名或密码错误、账号被禁用（code 均为 500）
     */
    @Override
    public LoginResultVO login(LoginDTO loginDTO) {
        // 取原始用户名：用于查库（保持现有匹配语义不变）
        String username = loginDTO.getUsername();
        // 限流维度必须归一化：MySQL 不区分大小写，限流 key 若不归一化，
        // 攻击者变换大小写/加空格即可把可尝试次数放大数倍
        String rateLimitKey = normalizeRateLimitKey(username);

        // 步骤1：频率限制检查，防止暴力破解
        long lockSeconds = rateLimiter.isLocked(rateLimitKey);
        if (lockSeconds > 0) {
            // 把剩余秒数向上取整成"分钟"，避免出现"请在 0 分钟后重试"这种误导性提示
            throw new BusinessException("登录尝试过于频繁，请在 " + (lockSeconds / 60 + 1) + " 分钟后重试");
        }

        // 步骤2：查询用户（使用 LambdaQueryWrapper 进行类型安全的条件查询）
        // 按用户名等值查询，依赖用户名唯一；若存在重复数据 selectOne 会抛 TooManyResultsException
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
        if (user == null) {
            // 用户不存在，记录失败次数（不暴露具体是用户名还是密码错误，提高安全性）
            // 注意：不存在的用户名同样计数，可用于减缓"撞库"式的用户名探测
            rateLimiter.recordFailure(rateLimitKey);
            throw new BusinessException("用户名或密码错误");
        }

        // 步骤3：验证密码 —— BCrypt 密文比对
        // matches(明文, 密文)：内部会从密文中取出盐重新哈希，因此不能反向解密，也不能用 equals 比较
        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            // 密码错误，同样记录失败次数
            rateLimiter.recordFailure(rateLimitKey);
            throw new BusinessException("用户名或密码错误");
        }

        // 步骤4：检查账号是否被禁用
        // 放在密码校验之后：只有凭据正确者才配知道"该账号被禁用"
        // 注意：status 为包装类型，此处自动拆箱，历史数据为 NULL 时会抛 NPE
        if (user.getStatus() == 0) {
            throw new BusinessException("账号已被禁用，请联系管理员");
        }

        // 步骤5：登录成功，清除失败计数
        // 必须清除，否则之前的失败次数会一直累计到锁定，造成"正常用户莫名被锁"
        rateLimiter.clearAttempts(rateLimitKey);

        // 步骤6：生成 JWT Token（包含用户ID、用户名、角色）
        // 注意 Token 中不含 enterpriseId，所以它必须从用户记录中现取
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), user.getEnterpriseId());
    }

    /**
     * 用户注册 —— 创建新用户并自动登录
     * <p>
     * 执行步骤：
     * <ol>
     *   <li>用户名唯一性检查 —— 确保用户名不重复</li>
     *   <li>密码加密 —— 使用 BCrypt 对密码进行单向加密</li>
     *   <li>创建用户记录 —— 插入数据库</li>
     *   <li>签发Token —— 注册成功自动登录</li>
     * </ol>
     * <p>
     * 使用 @Transactional 确保用户创建操作的原子性
     * <p>
     * <b>注意（易踩坑处）</b>
     * <ul>
     *   <li>步骤0 的角色白名单是本方法<b>最重要</b>的安全控制：注册接口匿名可访问，
     *       若直接采用客户端传入的 role，任何人都能自封 ADMIN。归一化（trim + 大写）
     *       与白名单校验缺一不可 —— 只做归一化不校验，等于没校验。</li>
     *   <li>唯一性判断是"先 count 再 insert"两步操作，<b>并发下并不安全</b>：
     *       两个请求可能同时 count 到 0。事务默认隔离级别（可重复读）也不会阻止这种"写偏斜"。
     *       好在表上有唯一索引 {@code uk_username} 兜底，重复数据不会真的写进去，
     *       但第二个请求拿到的是 {@code DuplicateKeyException}（表现为 500），
     *       而不是友好的"用户名已存在"。</li>
     *   <li><b>逻辑删除的坑</b>：{@code selectCount} 只统计未删除记录，
     *       而 {@code uk_username} 不包含 {@code deleted} 列 ——
     *       用"已注销账号"的用户名重新注册会通过唯一性检查、却在 insert 时撞索引报 500。</li>
     *   <li>注册<b>不创建企业记录</b>：{@code registerDTO.enterpriseName} 被完全忽略，
     *       也没有为 {@code enterpriseId} 赋值（返回值显式传 null）。</li>
     *   <li>注册<b>不校验</b>密码强度、不做手机号验证码校验，也不限制注册频率，
     *       存在被脚本批量注册的风险。</li>
     *   <li>密码在此处就被加密为 BCrypt 密文；{@code User} 实体自带的 {@code toString()}
     *       会输出该密文，切勿在日志中打印整个实体。</li>
     * </ul>
     *
     * @param registerDTO 注册请求参数（用户名、密码、手机号、角色、企业名称），不可为 null
     * @return 包含 Token 和用户信息的注册结果，{@code enterpriseId} 恒为 null
     * @throws BusinessException 角色不在自助注册白名单内（code=400）、用户名已存在（code=500）
     */
    @Override
    @Transactional
    public LoginResultVO register(RegisterDTO registerDTO) {
        // 步骤0：角色白名单校验 —— 防止通过注册接口自封管理员（未授权提权）
        // 先归一化再比对：容忍前端传入 "producer"、" PRODUCER " 这类写法
        // 用 Locale.ROOT 而不是默认 Locale，避免土耳其语环境下 'i' 转大写变成 'İ' 的经典坑
        String role = registerDTO.getRole() == null
                ? "" : registerDTO.getRole().trim().toUpperCase(Locale.ROOT);
        if (!SELF_REGISTER_ALLOWED_ROLES.contains(role)) {
            // 用 400 表达"客户端传入的角色不合法"，与"用户名已存在"这类业务冲突区分开
            throw new BusinessException(400, "角色不合法，仅支持注册为产废企业(PRODUCER)或处置企业(DISPOSER)");
        }

        // 步骤1：检查用户名是否已存在
        // 用 count 而不是 selectOne：只关心"有没有"，避免把整行数据（含密文）读出来
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, registerDTO.getUsername()));
        if (count > 0) {
            throw new BusinessException("用户名已存在");
        }

        // 步骤2：创建用户对象并设置属性
        // 逐字段赋值而非 BeanUtil.copyProperties：显式列出可写入字段，防止将来 DTO 新增字段被静默带入
        User user = new User();
        user.setUsername(registerDTO.getUsername());
        // 密码使用 BCrypt 加密后存储，不保存明文
        // encode 内部生成随机盐，因此相同明文每次结果都不同
        user.setPassword(passwordEncoder.encode(registerDTO.getPassword()));
        user.setPhone(registerDTO.getPhone());
        // 存入归一化后的角色，保证库中取值规范统一（大写）
        user.setRole(role);
        user.setStatus(1);  // 默认状态为正常
        // 注意：enterpriseName 未使用，也未创建企业记录；enterpriseId / email 保持 null

        // 步骤3：插入数据库（MyBatis-Plus 自动填充 createTime）
        // 插入后 MyBatis-Plus 会把自增主键回填到 user.id，供下面签发 Token 使用
        userMapper.insert(user);

        // 步骤4：注册成功，直接生成 JWT Token（注册即登录）
        // 返回值最后一位显式传 null：注册流程没有企业，前端需容忍该字段为空
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), null);
    }

    /**
     * 获取当前登录用户信息 —— 从 Token 中解析用户ID并查询最新数据
     * <p>
     * 用于前端页面刷新时恢复用户状态，或获取用户最新信息。
     * 支持直接传入 Bearer Token 格式（自动去除"Bearer "前缀）。
     * <p>
     * <b>注意（易踩坑处）</b>
     * <ul>
     *   <li>本方法只做<b>签名与存在性</b>校验，<b>不</b>校验 {@code status}：
     *       账号被禁用后，只要旧 Token 未过期，本接口依然会正常返回用户信息。
     *       要真正断开已禁用账号，需要在过滤器或本方法中补一次状态查询。</li>
     *   <li>Token 解析失败会抛 JJWT 的 {@code JwtException} / {@code NumberFormatException}，
     *       本方法<b>未捕获也未转换</b>为 {@code BusinessException}，
     *       因此会落到全局兜底处理器，表现为 HTTP 500 而不是 401。
     *       又因为 {@code /api/auth/**} 属于白名单，过滤器不会提前拦下这个请求。</li>
     *   <li>前缀判断是大小写敏感的：{@code "bearer xxx"}（小写）不会被视为前缀，
     *       会被当作 Token 原文送去解析从而失败。</li>
     *   <li>返回对象里的 {@code token} 是<b>去前缀后</b>的值，与入参不一定字面相同，
     *       前端若原样回存需自行补回 {@code "Bearer "}。</li>
     * </ul>
     *
     * @param token Authorization 请求头中的 Token 值，允许带 "Bearer " 前缀；不可为 null
     * @return 用户基本信息，字段取自<b>数据库最新</b>记录而非 Token 中的快照
     * @throws BusinessException Token 解析出的用户已不存在（code=401）
     * @throws io.jsonwebtoken.JwtException Token 格式非法、签名错误或已过期（未转换为业务异常）
     */
    @Override
    public LoginResultVO getCurrentUser(String token) {
        // 如果携带 "Bearer " 前缀，先去除
        // 判断前先判 null：token 为 null 时 startsWith 会抛 NPE，这里提前放行给下游统一报错
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }
        // 从 Token 中解析出用户ID
        // 注意：此处的身份完全来自 Token，绝不接受调用方传入的 userId（防越权）
        Long userId = jwtUtil.getUserIdFromToken(token);
        // 查询最新的用户信息
        // 重新查库而不是回显 Token 内容：库里可能有更新的用户名/角色/企业绑定
        User user = userMapper.selectById(userId);
        if (user == null) {
            // 用户已被删除（逻辑删除后 selectById 查不到），Token 虽有效但身份已不存在
            throw new BusinessException(401, "用户不存在");
        }
        return new LoginResultVO(token, user.getId(), user.getUsername(), user.getRole(), user.getEnterpriseId());
    }
}
