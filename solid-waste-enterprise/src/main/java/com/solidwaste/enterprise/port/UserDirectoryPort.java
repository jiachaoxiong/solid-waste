package com.solidwaste.enterprise.port;

import com.solidwaste.enterprise.vo.UserBrief;

import java.util.Collection;
import java.util.Map;

/**
 * 用户目录端口 —— 企业模块向"用户/认证"侧索要用户信息的最小入口
 * <p>
 * <b>为什么需要端口而不是直接注入 Mapper</b>：企业模块（{@code solid-waste-enterprise}）
 * 的依赖只有 {@code solid-waste-common}，<b>看不到 auth 模块</b>的 {@code UserMapper} 与
 * {@code User} 实体。而"按用户名添加成员"必须查 {@code t_user}。
 * 于是这里只声明能力，实现放在 {@code solid-waste-server} —— 那是唯一同时看得见
 * auth 与 enterprise 的模块。同一套依赖倒置在本工程已有先例：
 * {@code com.solidwaste.ai.quota.AiQuotaPort}（接口在 ai）、
 * {@code com.solidwaste.quota.AiQuotaServiceImpl}（实现在 server）。
 * <p>
 * <b>为什么不让企业模块自己写 SQL 查 t_user</b>：能跑，但会把用户表的列名固化到第二个模块里，
 * 改用户表要同时改两处；而且 {@code UserMapper} 的 javadoc 已明确约定
 * "其它模块需要用户信息时应通过服务接口获取"。
 * <p>
 * <b>实现方必须遵守的约定</b>
 * <ul>
 *   <li><b>查不到返回 null，不抛异常</b>：用户不存在是正常的业务分支（管理员输错了用户名），
 *       由调用方翻译成 404 业务码；抛异常会让"输错一个名字"变成一次 500 或一段堆栈日志。</li>
 *   <li><b>绝不返回密码哈希等敏感字段</b>：返回值只有 {@link UserBrief} 的三个字段。</li>
 *   <li><b>批量查询要处理空集合</b>：{@code IN ()} 是非法 SQL，空输入应直接返回空 Map。</li>
 * </ul>
 */
public interface UserDirectoryPort {

    /**
     * 按登录用户名查用户
     *
     * @param username 登录用户名（精确匹配，大小写是否敏感由 t_user 的排序规则决定）
     * @return 用户摘要；不存在时返回 {@code null}
     */
    UserBrief findByUsername(String username);

    /**
     * 批量查用户名（用于成员列表显示）
     * <p>
     * 一次查回所有成员的用户名，而不是在循环里逐个查 —— 成员列表是页面级查询，
     * N+1 次查询会把一次页面加载放大成几十次数据库往返。
     *
     * @param userIds 用户ID集合，可为空
     * @return 用户ID → 用户名；集合为空时返回空 Map；某个ID已不存在时该键<b>缺席</b>
     *         （调用方需按"未知用户"处理，而不是取到 null）
     */
    Map<Long, String> findUsernames(Collection<Long> userIds);
}
