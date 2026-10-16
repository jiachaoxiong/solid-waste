package com.solidwaste.enterprise.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 添加企业成员请求 DTO
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>只收用户名，不收 userId</b>：管理员在界面上知道的是"张三的用户名"，
 *       不是数据库主键。让前端传 userId 会把"选人"变成"抄 ID"，也给了越权者
 *       一个直接指定任意数字的入口（虽然服务端仍会校验同企业，但没有必要留这个面）。</li>
 *   <li><b>企业归属不由请求决定</b>：本 DTO 里<b>没有</b> enterpriseType / enterpriseId，
 *       操作人和目标企业一律由服务端从 JWT 推导 —— 否则管理员可以填任意企业ID把别人拉进来。</li>
 *   <li><b>memberRole 允许缺省</b>：不填按普通员工（STAFF）处理；只有企业管理员
 *       （{@code ADMIN}）才能把别人也设为管理员，这一判断在 Service 里做。</li>
 *   <li><b>用户名长度上限 50</b>：与 {@code t_user.username} 的定义保持一致，
 *       超长输入在进数据库前就被拦下（而不是等 MySQL 报数据截断错误）。</li>
 * </ul>
 */
@Data
public class EnterpriseMemberDTO {

    /**
     * 待添加成员的登录用户名
     * <p>
     * 必须是**已注册且角色与本单位一致**的账号：产生企业只能加产生企业账号，
     * 处置企业只能加处置企业账号，管理员账号（ADMIN）不属于任何企业、不可添加。
     */
    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名长度不能超过 50 个字符")
    private String username;

    /**
     * 成员角色：{@code ADMIN}（企业管理员，可管理成员与转交记忆）或 {@code STAFF}（普通员工）
     * <p>
     * 缺省为 STAFF。这里用正则而不是枚举校验：非法值必须<b>报错</b>而不是被静默当成 STAFF
     * （静默降级会让"我以为加了个管理员"变成一个查不出来的权限问题）。
     */
    @Pattern(regexp = "ADMIN|STAFF", message = "成员角色只能是 ADMIN 或 STAFF")
    private String memberRole = "STAFF";
}
