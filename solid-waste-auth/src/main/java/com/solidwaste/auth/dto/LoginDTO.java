package com.solidwaste.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 登录请求数据传输对象 —— 封装登录接口的请求参数
 * <p>
 * 使用 Jakarta Validation 注解进行参数校验，非空校验在 Controller 层由 @Valid 触发
 * <p>
 * <b>为什么单独定义 DTO 而不直接接收 {@link com.solidwaste.auth.entity.User} 实体</b>
 * <ul>
 *   <li>实体的字段远多于登录所需（role、status、enterpriseId、id 等），
 *       直接绑定等于把"哪些字段可由客户端写入"的决定权交给了实体结构，
 *       攻击者只要多传一个 {@code "status":0} 或 {@code "role":"ADMIN"} 就可能批量赋值（mass assignment）。</li>
 *   <li>DTO 是接口契约的显式快照：字段增减会直接体现在这里，便于审查与文档化。</li>
 * </ul>
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>{@code password} 是<b>明文</b>，安全性完全依赖传输层（生产环境必须启用 HTTPS）；
 *       服务端只做 BCrypt 比对，不保存、也不打印明文密码，日志中切勿输出本对象
 *       （Lombok 的 {@code @Data} 会为 {@code toString()} 打印全部字段，包含密码）。</li>
 *   <li>{@code @NotBlank} 只保证"非空且去空格后非空"，<b>不校验</b>长度与复杂度；
 *       登录接口不做强度校验是有意的 —— 强度规则只在注册时生效，
 *       若登录也校验，历史弱密码账号会直接无法登录。</li>
 *   <li>本类没有对 {@code username} 做大小写归一化，是否区分大小写取决于数据库排序规则，
 *       而登录限流的计数键直接用原始用户名，两者不一致时可能形成限流绕过（详见
 *       {@link com.solidwaste.auth.service.LoginRateLimiter}）。</li>
 *   <li>本类<b>不包含</b>验证码、图形码等字段，防机器人完全依赖频率限制。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
public class LoginDTO {

    /**
     * 用户名 —— 不能为空
     * <p>
     * 取值原样用于两处：① 数据库按用户名等值查询；② 作为登录限流的计数键。
     * 注意不要在此处 trim 或转小写，否则会与限流键、库中数据产生不一致。
     */
    @NotBlank(message = "用户名不能为空")
    private String username;

    /**
     * 密码 —— 不能为空，明文传输，服务端使用 BCrypt 比对
     * <p>
     * 注意：BCrypt 只取密文的前 72 字节参与哈希，超长密码会被静默截断；
     * 因此注册端若允许超长密码，第 73 字节之后的差异不会影响校验结果。
     */
    @NotBlank(message = "密码不能为空")
    private String password;
}
