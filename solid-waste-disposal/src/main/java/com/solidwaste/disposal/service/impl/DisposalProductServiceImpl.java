package com.solidwaste.disposal.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.disposal.dto.DisposalProductDTO;
import com.solidwaste.disposal.entity.DisposalProduct;
import com.solidwaste.disposal.mapper.DisposalProductMapper;
import com.solidwaste.disposal.service.DisposalProductService;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 再生产品服务实现
 * <p>
 * <b>职责</b>：维护处置企业的再生产品清单 —— 列表查询（仅上架）、新增（默认上架）、
 * 修改与软删除；所有写操作都先查实体、再做归属校验、最后落库。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li><b>越权校验</b>：{@code t_disposal_product.disposer_id} 存的是<b>企业ID</b>，
 *       而接口层传入的是 JWT 里的<b>用户ID</b>，因此统一由 {@link #assertProductOwner}
 *       先按 userId 反查企业，再与产品归属比对，不一致直接抛 403。</li>
 *   <li><b>软删除</b>：删除只把 {@code status} 置 0（下架），记录不物理删除，
 *       列表查询固定过滤 {@code status = 1}，因此下架产品对业务侧不可见。</li>
 *   <li><b>事务</b>：写方法均标注 {@code @Transactional}；单表操作本身不需要事务，
 *       这里是为「查实体 → 校验 → 更新」这一读改写序列保留回滚语义，并便于后续扩展。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@link #listByDisposer} / {@link #add} 接收的是<b>企业ID</b>，
 * 而 {@link #update} / {@link #delete} 接收的是<b>用户ID</b>，调用方必须区分，
 * 否则会出现「查不到数据」或「明明是自己的产品却 403」。
 *
 * @author solid-waste
 */
@Service
@RequiredArgsConstructor
public class DisposalProductServiceImpl implements DisposalProductService {

    private final DisposalProductMapper productMapper;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;

    /**
     * 校验产品归属 —— 只允许操作本企业的产品
     * <p>
     * t_disposal_product.disposer_id 存的是<b>企业ID</b>，JWT 中只有 userId，需先转换再比对。
     *
     * 注意：查不到企业记录（用户尚未完善企业信息）与「企业不匹配」被合并处理，
     * 一律按 403 抛出 —— 不向前端暴露「该产品属于哪个企业」这类信息，避免被枚举探测。
     *
     * @param product        产品实体
     * @param disposerUserId 当前登录用户ID（来自 JWT）
     * @throws BusinessException 无权操作时抛出 403
     */
    private void assertProductOwner(DisposalProduct product, Long disposerUserId) {
        DisposerEnterprise enterprise = disposerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerUserId));
        if (enterprise == null || !enterprise.getId().equals(product.getDisposerId())) {
            throw new BusinessException(403, "无权操作此产品");
        }
    }

    /**
     * 查询处置企业的产品列表
     * <p>
     * 只返回上架状态（status=1）的产品，按创建时间倒序。
     * <p>
     * 注意：{@code disposerId} 必须是<b>企业ID</b>。若误传用户ID，查询条件不会命中任何行，
     * 结果是静默返回空列表而不报错 —— 前端表现为「产品列表为空」。
     *
     * @param disposerId 处置企业ID
     * @return 上架产品列表
     */
    @Override
    public List<DisposalProduct> listByDisposer(Long disposerId) {
        return productMapper.selectList(
                new LambdaQueryWrapper<DisposalProduct>()
                        .eq(DisposalProduct::getDisposerId, disposerId)
                        .eq(DisposalProduct::getStatus, 1) // 只查询上架产品
                        .orderByDesc(DisposalProduct::getCreateTime));
    }

    /**
     * 新增再生产品
     * <p>
     * 将DTO属性复制到实体，设置企业ID和初始上架状态后插入数据库。
     * <p>
     * 注意：{@code disposerId} 必须是<b>企业ID</b>；本方法<b>不做任何归属校验</b>，
     * 归属正确性完全依赖调用方（Controller）用 JWT 解析出的企业ID。
     *
     * @param disposerId 处置企业ID
     * @param dto        产品信息
     */
    @Override
    @Transactional
    public void add(Long disposerId, DisposalProductDTO dto) {
        DisposalProduct product = new DisposalProduct();
        BeanUtil.copyProperties(dto, product);
        // 归属企业写的是企业ID（不是用户ID），写错会导致产品后续无法被任何企业查到
        product.setDisposerId(disposerId);
        product.setStatus(1); // 默认上架
        productMapper.insert(product);
    }

    /**
     * 修改再生产品
     * <p>
     * 校验产品存在后更新，忽略不可修改字段（id、disposerId、createTime）。
     * <p>
     * 注意：{@code disposerUserId} 是<b>用户ID</b>（JWT 中的 userId），
     * 不是企业ID；归属校验在 {@link #assertProductOwner} 内部完成 userId → 企业ID 的换算。
     *
     * @param productId 产品ID
     * @param disposerUserId 当前登录用户ID（来自 JWT，用于归属校验）
     * @param dto       修改后的产品信息
     * @throws BusinessException 如果产品不存在
     * @throws BusinessException 如果该产品不属于当前登录用户所属企业（403）
     */
    @Override
    @Transactional
    public void update(Long productId, Long disposerUserId, DisposalProductDTO dto) {
        DisposalProduct product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException("产品不存在");
        }
        // 归属校验：只能修改本企业的产品
        assertProductOwner(product, disposerUserId);
        // 忽略不可修改字段
        // 忽略 id 防篡改主键、disposerId 防把产品过户给他人企业、createTime 防伪造创建时间
        BeanUtil.copyProperties(dto, product, "id", "disposerId", "createTime");
        productMapper.updateById(product);
    }

    /**
     * 删除再生产品（软删除）
     * <p>
     * 将产品状态设为下架（status=0），不物理删除数据库记录。
     * <p>
     * 注意：{@code disposerUserId} 是<b>用户ID</b>；下架是幂等的 ——
     * 对已下架的产品再次调用不会报错，但由于列表只查 status=1，业务上无感知。
     *
     * @param productId 产品ID
     * @param disposerUserId 当前登录用户ID（来自 JWT，用于归属校验）
     * @throws BusinessException 如果产品不存在
     * @throws BusinessException 如果该产品不属于当前登录用户所属企业（403）
     */
    @Override
    @Transactional
    public void delete(Long productId, Long disposerUserId) {
        DisposalProduct product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException("产品不存在");
        }
        // 归属校验：只能删除本企业的产品
        assertProductOwner(product, disposerUserId);
        // 软删除：只把状态置为下架，不物理删除记录，历史数据仍可追溯
        product.setStatus(0); // 下架
        productMapper.updateById(product);
    }
}
