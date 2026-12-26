package com.solidwaste.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求数据传输对象 —— 封装注册接口的请求参数
 * <p>
 * 使用 Jakarta Validation 注解进行参数校验：
 * <ul>
 *   <li>用户名、密码、手机号、角色、企业名称均不能为空</li>
 *   <li>手机号需符合中国大陆手机号格式（1 开头，第二位 3-9，共11位）</li>
 * </ul>
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>校验分两层，缺一不可</b>：本类只负责"字段是否填写、格式是否合法"（语法层），
 *       而"这个角色能不能自助注册""这个用户名是否已被占用"属于业务规则，
 *       在 {@link com.solidwaste.auth.service.AuthService#register} 中判定。
 *       例如 {@code role} 上的 {@code @NotBlank} 只保证非空，
 *       传 {@code "ADMIN"} 同样能通过校验，必须靠服务层的白名单拦截。</li>
 *   <li><b>字段命名与实体保持一致</b>：{@code username / password / phone / role} 与
 *       {@link com.solidwaste.auth.entity.User} 同名，便于人工核对赋值关系；
 *       服务实现里是逐字段显式拷贝，而非 {@code BeanUtil.copyProperties} 整体复制，
 *       以避免将来实体新增字段时被静默带入。</li>
 *   <li><b>本接口对未认证用户开放</b>，因此 DTO 中出现的每个字段都要先假设其取值完全不可信。</li>
 * </ul>
 * <p>
 * <b>注意（易踩坑处）</b>
 * <ul>
 *   <li>没有确认密码（{@code confirmPassword}）、没有密码强度与长度校验，
 *       也没有邮箱/验证码验证环节 —— 这些都不是"遗漏的隐藏功能"，确实尚未实现。</li>
 *   <li>{@code enterpriseName} 目前<b>不会被落库</b>：服务实现没有据此创建企业记录，
 *       返回结果里的 {@code enterpriseId} 恒为 null。字段保留是为了兼容既有前端表单，
 *       不要误以为"填了就会建企业"。</li>
 *   <li>手机号只做格式正则校验，<b>不做唯一性校验</b>，同一手机号可注册多个账号。</li>
 *   <li>用户名唯一性由"先 count 再 insert"两步判断，高并发下仍可能插入重复用户名，
 *       真正的兜底应依赖数据库唯一索引。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
public class RegisterDTO {

    /**
     * 用户名 —— 注册后不可修改，需保证唯一性
     * <p>
     * 落库时按<b>原样</b>保存（不 trim、不转大小写），
     * 因此"前后空格"与"大小写差异"都会被视为不同的用户名输入，
     * 唯一性判断能否拦住它们取决于数据库的排序规则（是否区分大小写）。
     * <p>
     * <b>已补长度上限</b>（此前只有 {@code @NotBlank}）：
     * 用户名会被直接拼进 Redis 限流 key（{@code login:fail:<username>}），
     * 不限长意味着攻击者可以用超长用户名放大 Redis 内存占用；
     * 同时它也是数据库列宽的约束，不应等到插入时才报错。
     */
    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 32, message = "用户名长度需在 3 到 32 个字符之间")
    private String username;

    /**
     * 密码 —— 明文传输，服务端使用 BCrypt 加密后存储
     * <p>
     * <b>已补齐强度校验</b>（此前只有 {@code @NotBlank}，任何长度、任何复杂度的密码
     * 都能注册成功，攻击者可直接注册弱口令账号；也允许超长输入，而 BCrypt 只取前
     * 72 字节，超长部分被静默忽略）。
     * <p>
     * 规则：8~64 位，且至少包含「字母」与「数字」两类字符。
     * 刻意<b>不</b>要求大小写混合与特殊字符 —— 注册接口对匿名用户开放，
     * 规则过严会显著降低真实用户的注册转化率，而收益主要来自「挡住脚本批量弱口令」。
     * <p>
     * 上限 64 位的原因：BCrypt 只使用前 72 字节，再长也不会提升强度，
     * 但会白占哈希计算时间（BCrypt 是 CPU 敏感操作，登录接口压测时需留意）。
     * <p>
     * <b>注意</b>：登录接口（{@code LoginDTO}）<b>刻意不加</b>长度与复杂度校验 ——
     * 登录只做凭据比对，对历史弱口令账号加严会直接把它们锁在门外，
     * 那是「改密流程」要解决的问题，不是登录接口该拦的。
     */
    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 64, message = "密码长度需在 8 到 64 位之间")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$",
            message = "密码需同时包含字母和数字")
    private String password;

    /**
     * 手机号 —— 用于联系和身份验证，需符合格式：1[3-9]xxxxxxxxx
     * <p>
     * 正则不校验号段真实性，也不做唯一性约束；历史上号段会调整，
     * 若要求更严格需同时维护号段白名单。
     */
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    /**
     * 用户角色 —— PRODUCER（产生企业用户）或 DISPOSER（处置企业用户）
     * <p>
     * 这里<b>只校验非空</b>，取值合法性由服务层的白名单
     * （{@code SELF_REGISTER_ALLOWED_ROLES}）判定，并会做 trim + 转大写归一化；
     * 因此 {@code producer}、{@code " PRODUCER "} 均可被接受，而 {@code ADMIN} 会被拒绝。
     */
    @NotBlank(message = "用户角色不能为空")
    private String role;

    /**
     * 企业名称 —— 注册时同步创建关联企业
     * <p>
     * 注意：与上方字段说明不同，当前实现<b>并未</b>据此创建企业记录，
     * 该值实际不会被使用，仅作为必填项存在。
     */
    @NotBlank(message = "企业名称不能为空")
    private String enterpriseName;
}
