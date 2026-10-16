package com.solidwaste.enterprise.service;

import com.solidwaste.enterprise.dto.EnterpriseMemberDTO;
import com.solidwaste.enterprise.vo.EnterpriseMemberVO;
import com.solidwaste.enterprise.vo.EnterpriseRef;

import java.util.List;

/**
 * 企业成员服务 —— 一家企业多个员工账号的归属与权限判定
 * <p>
 * <b>它是「用户 → 企业」的唯一权威入口</b>。在它之前，本系统只有"企业归属账号"
 * （{@code t_producer_enterprise.user_id} / {@code t_disposer_enterprise.user_id}）
 * 这一条隐式绑定，员工账号根本查不到自己属于哪家企业 ——
 * 于是"按企业配额"（AI token 计费）与"同企业内转交记忆"都无从落地。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>归属账号是隐式超级管理员</b>：{@code t_*_enterprise.user_id} 指向的账号天然属于本企业、
 *       天然是管理员，且<b>不在成员表里占一行</b>。这样历史数据无需迁移即可继续工作；
 *       代价是成员列表要把这一行"合成"出来（见 {@link #listMembers(Long)}）。</li>
 *   <li><b>一人一企业</b>：加成员时会拒绝"已属于其它企业"的账号。这是刻意的保守选择 ——
 *       一个人同时在两家企业里，会让"按企业配额"和"记忆属于谁"同时失去唯一答案。</li>
 *   <li><b>冲突时归属账号优先</b>：若某账号既是 A 企业的归属账号、又在 B 企业有一条成员记录，
 *       {@link #resolveEnterprise(Long)} 返回 A。这种脏数据理论上进不来（加成员时就拦），
 *       但历史数据或人工改库可能造成，此时必须有一个确定的答案而不是"看查询顺序"。</li>
 *   <li><b>停用而非删除</b>：{@link #disableMember(Long, Long)} 只把 {@code status} 置 0。
 *       被停用的人的历史记忆与转交审计仍需可查，删行会让"这个人的记忆去哪了"变成无解问题。</li>
 *   <li><b>企业身份是二元组</b>：所有方法都基于 {@link EnterpriseRef}（类型 + 企业ID），
 *       因为产生企业与处置企业的 id 空间彼此独立。</li>
 * </ul>
 */
public interface EnterpriseMemberService {

    /**
     * 解析某用户所属的企业
     * <p>
     * 这是"用户 → 企业"的权威判定，AI 配额计量与记忆转交都依赖它。
     *
     * @param userId 用户ID；为 null 时返回 null
     * @return 企业身份；该用户既不是归属账号、也不是任何企业的启用成员时返回 {@code null}
     *         （管理员账号、未注册企业资料的账号都属于这一类，调用方应按"不适用"处理）
     */
    EnterpriseRef resolveEnterprise(Long userId);

    /**
     * 判断某用户是否为其所属企业的管理员
     * <p>
     * 管理员 = 企业归属账号，或成员表里 {@code member_role = ADMIN} 且状态正常的成员。
     *
     * @param userId 用户ID
     * @return 无所属企业或不是管理员时返回 false（不抛异常：这是查询语义，不是错误）
     */
    boolean isAdmin(Long userId);

    /**
     * 判断某用户是否属于指定企业（<b>含已停用成员</b>）
     * <p>
     * 与 {@link #resolveEnterprise(Long)} 的区别在"停用"这一档：后者只认<b>启用中</b>的成员关系
     * （日常鉴权与配额归属都应该如此 —— 停用的人不该继续消耗企业额度），
     * 而本方法用于<b>历史归属</b>判断：离职员工的成员记录通常早已被停用，
     * 但"他曾经属于这家企业"依然成立。记忆转交正是最需要它的场景 ——
     * 若按"启用中"判断，离职交接（把离职者的记忆转给接手人）反而永远做不了。
     *
     * @param ref    企业身份（类型 + 企业ID）
     * @param userId 用户ID
     * @return 该用户是本企业归属账号、或在本企业有一条成员记录（不论状态）时返回 true；
     *         参数为 null 时返回 false（查询语义，不抛异常）
     */
    boolean isMemberOf(EnterpriseRef ref, Long userId);

    /**
     * 列出操作人所在企业的全部成员（含已停用、含合成出来的归属账号行）
     * <p>
     * 按创建顺序返回，不分页 —— 一家企业的员工数量级远小于分页阈值，
     * 引入分页只会让前端多一层"翻页也看不到全部"的困惑。
     *
     * @param operatorUserId 操作人用户ID（取自 JWT，不接受客户端传入企业ID）
     * @throws com.solidwaste.common.BusinessException 操作人无所属企业（400）或不是管理员（403）
     */
    List<EnterpriseMemberVO> listMembers(Long operatorUserId);

    /**
     * 按用户名添加成员
     * <p>
     * 已停用的旧成员会被<b>重新启用</b>并按本次请求更新角色，而不是报"唯一键冲突"——
     * 同一个人回到原企业是最常见的场景，报错会让管理员以为系统坏了。
     *
     * @param operatorUserId 操作人用户ID（必须是本企业管理员）
     * @param dto            请求体：用户名 + 角色（缺省 STAFF）
     * @throws com.solidwaste.common.BusinessException 用户名不存在（404）、角色与企业类型不符（400）、
     *         已是本企业成员（400）、已属于其它企业（400）、无权限（403）
     */
    EnterpriseMemberVO addMember(Long operatorUserId, EnterpriseMemberDTO dto);

    /**
     * 停用成员（保留记录与历史）
     *
     * @param operatorUserId 操作人用户ID（必须是本企业管理员）
     * @param memberUserId   被停用的成员用户ID
     * @throws com.solidwaste.common.BusinessException 目标不是本企业成员（404）、
     *         目标是企业归属账号（400，归属账号不可移除）、无权限（403）
     */
    void disableMember(Long operatorUserId, Long memberUserId);
}
