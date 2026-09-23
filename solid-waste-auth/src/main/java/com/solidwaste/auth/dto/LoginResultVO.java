package com.solidwaste.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 登录/注册响应视图对象 —— 统一认证成功后的返回数据结构
 * <p>
 * 包含 JWT Token 和用户基本信息，前端接收到后：
 * <ul>
 *   <li>将 Token 存储到 localStorage，后续请求通过 Authorization 头携带</li>
 *   <li>将用户信息存入状态管理（如 Pinia），用于页面权限控制和用户信息展示</li>
 * </ul>
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>只出不进</b>：本类是纯响应对象，服务端从不从请求体反序列化它，
 *       因此没有校验注解，也没有 {@code @NoArgsConstructor}。</li>
 *   <li><b>绝不包含密码字段</b>：{@link com.solidwaste.auth.entity.User#getPassword()} 的 BCrypt 密文
 *       一旦随响应返回就会离线爆破；登录/注册/获取当前用户三处都只挑选下面这几个字段，
 *       后续新增字段时务必确认不含敏感信息。</li>
 *   <li><b>企业ID 允许为 null</b>：管理员账号没有对应企业；注册流程目前也不创建企业记录，
 *       因此前端必须容忍 null，不能用它去请求企业详情接口而不判空。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code @AllArgsConstructor} 生成的是<b>按字段声明顺序</b>的构造器，
 * 而调用方（如 {@link com.solidwaste.auth.service.impl.AuthServiceImpl}）是按位置传参的。
 * 在中间插入或调整字段顺序会静默地改变语义 —— 例如把 {@code username} 与 {@code role}
 * 互换了位置仍然能编译通过（都是 String），却会让前端拿到错误的角色。
 * 新增字段请务必追加在末尾，并同步检查所有 {@code new LoginResultVO(...)} 的调用点。
 *
 * @author solid-waste
 */
@Data
@AllArgsConstructor
public class LoginResultVO {

    /**
     * JWT Token —— 用于后续 API 请求的身份认证，格式为 Bearer Token
     * <p>
     * 注意：字段值是<b>裸 JWT</b>（{@code header.payload.signature}），本身就<b>不含</b>
     * {@code "Bearer "} 前缀；请求头需由前端拼成 {@code Authorization: Bearer <token>}。
     * 服务端在 {@code getCurrentUser} 中返回的则是已剥离前缀的同一形式，两者可直接互存。
     */
    private String token;

    /**
     * 用户ID —— 数据库主键
     * <p>
     * 同时是 JWT 的主题（{@code sub}）；业务接口<b>不应</b>接收前端回传的该值作为身份，
     * 身份一律由服务端从 Token 解析（见 {@code CurrentUserUtil}）。
     */
    private Long userId;

    /**
     * 用户名 —— 用于前端展示
     */
    private String username;

    /**
     * 用户角色 —— PRODUCER（产生企业）、DISPOSER（处置企业）、ADMIN（管理员）
     * <p>
     * 该值由服务端从数据库用户记录读取，不是本次请求传入的；前端据此做菜单/路由控制时
     * 只能作为展示层便利，真正的权限判定必须在后端完成。
     */
    private String role;

    /**
     * 关联企业ID —— 产生企业或处置企业对应的企业主键，管理员为 null
     * <p>
     * 注意：用户注册时不创建企业记录，所以刚注册的账号此处为 null，
     * 需要用户在企业资料页完善后才会回填。
     */
    private Long enterpriseId;
}
