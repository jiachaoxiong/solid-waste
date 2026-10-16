package com.solidwaste.enterprise.vo;

/**
 * 用户摘要 —— 跨模块"按用户名查用户"的最小信息集
 * <p>
 * 这是 {@link com.solidwaste.enterprise.port.UserDirectoryPort} 的返回值：
 * 企业模块依赖只有 common（看不到 auth 模块的 {@code User} 实体），
 * 所以只能用这样一个"只有必要字段"的中立类型跨过模块边界。
 * <p>
 * <b>刻意不包含</b>密码哈希、手机号、邮箱等字段：添加成员只需要"这个账号存在吗、
 * 用户名是什么、角色对不对"，多带一个字段就多一条泄露路径（端口是接口，
 * 任何实现都可能被替换/被 mock，返回体越小越安全）。
 *
 * @param id       用户ID（t_user.id）—— 注意与<b>企业ID</b>区分，二者都是 Long
 * @param username 登录用户名（唯一）
 * @param role     角色（PRODUCER / DISPOSER / ADMIN，不带 {@code ROLE_} 前缀）
 */
public record UserBrief(Long id, String username, String role) {

    /**
     * 紧凑构造器 —— 用户ID 是后续所有写入的外键，为空说明上游查错了数据，
     * 必须在构造处就失败，而不是等到插入 {@code t_enterprise_member} 时才报一个看不懂的约束错误。
     */
    public UserBrief {
        if (id == null) {
            throw new IllegalArgumentException("用户ID不可为空");
        }
    }
}
