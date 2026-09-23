package com.solidwaste.enterprise.service;

import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.solidwaste.enterprise.entity.ProducerEnterprise;

/**
 * 产生企业服务接口 —— 产生企业端核心业务逻辑
 * <p>
 * 定义产生企业信息的查询和更新操作。
 * 产生企业是固废的源头（如工厂、建筑工地），可以在平台上发布固废信息。
 * <p>
 * <b>方法参数中两个 ID 的语义（务必看清）</b>：
 * <ul>
 *   <li>{@code userId} 参数是<b>用户ID</b>（登录账号 / JWT 身份）：用于定位"我自己的企业资料"。</li>
 *   <li>{@code id} 参数是<b>企业ID</b>（实体主键）：用于查看"某个企业的公开资料"。</li>
 *   <li>二者都是 Long，传错不会报错，只会查不到数据或查到别人的企业，调用时请对照方法名确认。</li>
 * </ul>
 * <p>
 * <b>实现约定</b>：查询方法在企业资料未完善时<b>抛异常</b>而不是返回 null，调用方无需判空；
 * 更新方法兼具"新增"与"修改"两种语义，并且任何一次写入都会把审核状态重置为待审。
 *
 * @see com.solidwaste.enterprise.service.impl.ProducerEnterpriseServiceImpl 具体实现
 */
public interface ProducerEnterpriseService {

    /**
     * 获取当前登录用户关联的产生企业信息
     * <p>
     * 注意：入参是<b>用户ID</b>（不是企业ID），企业ID需从返回对象的 {@code getId()} 获取。
     *
     * @param userId 用户ID
     *                —— 由 Controller 从 JWT 解析（{@code CurrentUserUtil.getUserId()}），不可为 null
     * @return 产生企业完整信息
     *         —— 非 null；资料未完善时抛异常而不是返回 null，调用方无需判空
     * @throws com.solidwaste.common.BusinessException 当企业信息未完善时
     *         （提示用户先完善企业信息）
     */
    ProducerEnterprise getCurrentEnterprise(Long userId);

    /**
     * 更新产生企业信息（新增或修改）
     * <p>
     * 修改后将审核状态重置为待审核(0)，需要管理员重新审核。
     * <p>
     * 注意：本方法即"注册/完善资料"入口 —— 库里没有记录就插入，有记录就更新，
     * 调用方不需要（也无法）区分新增与修改；执行后审核状态<b>必定</b>变为 0，
     * 即使本次提交的内容与库中完全一致。
     * <p>
     * 注意：{@code dto} 中未传的字段会被当作 null 覆盖到实体上（不做忽略空值处理），
     * 表单需整份提交，否则历史数据会被清空。
     *
     * @param userId 用户ID
     *                —— 由 JWT 解析，不可为 null；用于判断是新增还是更新，也会在新增时写入 userId
     * @param dto    企业信息 DTO
     *                —— 必填字段由 {@code @Valid} 在 Controller 层校验，不可为 null
     */
    void updateEnterprise(Long userId, ProducerEnterpriseDTO dto);

    /**
     * 根据ID查询企业公开信息
     * <p>
     * 适用于平台其他用户查看产生企业的基本信息和行业类型。
     * <p>
     * 注意：入参是<b>企业ID</b>（不是用户ID）；本方法不做归属校验，任何登录用户都可查询任意企业，
     * 属于公开信息接口，因此实现中不应对返回值附加敏感字段。
     *
     * @param id 企业ID
     *           —— t_producer_enterprise 主键，不可为 null
     * @return 产生企业基本信息
     *         —— 非 null
     * @throws com.solidwaste.common.BusinessException 当企业不存在时
     */
    ProducerEnterprise getEnterpriseById(Long id);

    /**
     * 管理端审核产生企业（通过 / 驳回）
     * <p>
     * <b>为什么审核要按类型走独立方法，而不是"先查产生企业、查不到再查处置企业"</b>：
     * 两张表的主键各自独立自增，同一条合并列表里存在大量"id 相同、类型不同"的记录
     * （实测种子数据：产生企业 id 1..7、处置企业 id 1..6，6/6 全部冲突）。
     * 按 id 盲探会让用户在处置企业那一行点「通过」时<b>误审同 id 的产生企业</b> ——
     * 一个从未被审核过的企业被标记为审核通过。因此审核入口必须显式给出企业类型。
     * <p>
     * 注意：入参 {@code id} 是<b>产生企业表的主键</b>，绝不会被解释为处置企业ID；
     * 本方法<b>不做权限校验</b>，调用方（管理端）必须先通过 ADMIN 鉴权。
     * <p>
     * 注意：审核结论是<b>直接覆盖写</b> {@code auditStatus}，重复调用幂等；
     * 审核通过后企业端再次提交资料会把状态重置回待审(0)，这属于预期行为。
     *
     * @param id     产生企业ID（t_producer_enterprise 主键）
     *               —— 不可为 null；不存在（或已逻辑删除）时返回 false，不抛异常
     * @param status 目标审核状态
     *               —— 只应传 {@link AuditStatusEnum#APPROVED} 或 {@link AuditStatusEnum#REJECTED}；
     *               传 {@code PENDING} 会把企业"打回待审"，语义上不属于审核操作
     * @return {@code true} 表示企业存在且已更新；{@code false} 表示企业不存在（未做任何写入）
     */
    boolean auditEnterprise(Long id, AuditStatusEnum status);
}
