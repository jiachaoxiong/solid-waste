package com.solidwaste.enterprise.service;

import com.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.solidwaste.enterprise.entity.DisposerEnterprise;

/**
 * 处置企业服务接口 —— 处置企业端核心业务逻辑
 * <p>
 * 定义处置企业信息的查询和更新操作。
 * 简历重点：本接口的实现类使用 Redis 缓存 + Spring Cache 注解，
 * 实现了企业信息的高效查询，将高频查询响应时间降低一个数量级。
 * <p>
 * <b>方法参数中两个 ID 的语义（务必看清）</b>：
 * <ul>
 *   <li>{@code userId} 是<b>用户ID</b>（JWT 身份），用于定位当前账号自己的处置企业资料；
 *       处置订单落库需要的是企业ID，必须先换算。</li>
 *   <li>{@code id} 是<b>企业ID</b>（实体主键），用于查看任意企业的公开资料。</li>
 * </ul>
 * <p>
 * <b>缓存约定与注意点</b>：
 * <ul>
 *   <li>两个查询方法都带 {@code @Cacheable}，缓存键分别为
 *       {@code enterprise::disposer:userId:{userId}} 与 {@code enterprise::disposer:id:{id}}；
 *       同一个企业可能同时存在两份缓存，各自独立失效。</li>
 *   <li>{@code updateEnterprise} 只清除 <b>userId 维度</b>的键，按 id 维度的缓存要等 TTL 过期；
 *       管理端审核（直接操作 Mapper）不会清除任何缓存。</li>
 *   <li>与产生企业服务不同：这里的查询结果会被序列化进 Redis，
 *       实体字段结构调整时需考虑线上缓存的兼容性。</li>
 * </ul>
 *
 * @see com.solidwaste.enterprise.service.impl.DisposerEnterpriseServiceImpl 具体实现
 */
public interface DisposerEnterpriseService {

    /**
     * 获取当前登录用户关联的处置企业信息
     * <p>
     * 优先从 Redis 缓存读取，缓存未命中时查询 MySQL 并自动缓存。
     * <p>
     * 注意：入参是<b>用户ID</b>（不是企业ID）；异常不会被缓存，因此资料未完善时每次调用都会真的查库。
     *
     * @param userId 用户ID
     *                —— 由 Controller 从 JWT 解析，不可为 null；同时作为缓存键的一部分
     * @return 处置企业完整信息
     *         —— 非 null
     * @throws com.solidwaste.common.BusinessException 当企业信息未完善时
     *         （该异常不会被缓存）
     */
    DisposerEnterprise getCurrentEnterprise(Long userId);

    /**
     * 更新处置企业信息（新增或修改）
     * <p>
     * 修改后自动清除 Redis 缓存，并将审核状态重置为待审核(0)。
     * <p>
     * 注意：本方法只清 {@code userId} 维度的缓存键；其他服务若持有企业对象（如订单 VO 里的企业名）
     * 需要靠 TTL 自然过期，不能假设调用后立刻全站一致。
     * <p>
     * 注意：{@code dto} 中未传的字段会被 null 覆盖到实体（不过滤空值），表单请整份提交。
     *
     * @param userId 用户ID
     *                —— JWT 身份，不可为 null；用于判断新增还是更新，也是缓存清除键的一部分
     * @param dto    企业信息 DTO
     *                —— 不可为 null（必填项由 {@code @Valid} 在 Controller 层校验）
     */
    void updateEnterprise(Long userId, DisposerEnterpriseDTO dto);

    /**
     * 根据ID查询企业公开信息
     * <p>
     * 查询结果自动缓存到 Redis，适用于平台其他用户查看企业详情。
     * <p>
     * 注意：入参是<b>企业ID</b>（不是用户ID）；本方法不做归属校验（公开信息），
     * 缓存的是"公开资料"，因此不应在此返回值上追加敏感字段，否则会一并缓存出去。
     *
     * @param id 企业ID
     *           —— t_disposer_enterprise 主键，不可为 null；同时作为缓存键的一部分
     * @return 处置企业基本信息
     *         —— 非 null
     * @throws com.solidwaste.common.BusinessException 当企业不存在时
     *         （该异常不会被缓存，不会出现"缓存穿透固化"）
     */
    DisposerEnterprise getEnterpriseById(Long id);
}
