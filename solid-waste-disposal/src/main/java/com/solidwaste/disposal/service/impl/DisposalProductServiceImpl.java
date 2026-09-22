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
     *
     * @param disposerId 处置企业ID
     * @param dto        产品信息
     */
    @Override
    @Transactional
    public void add(Long disposerId, DisposalProductDTO dto) {
        DisposalProduct product = new DisposalProduct();
        BeanUtil.copyProperties(dto, product);
        product.setDisposerId(disposerId);
        product.setStatus(1); // 默认上架
        productMapper.insert(product);
    }

    /**
     * 修改再生产品
     * <p>
     * 校验产品存在后更新，忽略不可修改字段（id、disposerId、createTime）。
     *
     * @param productId 产品ID
     * @param dto       修改后的产品信息
     * @throws BusinessException 如果产品不存在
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
        BeanUtil.copyProperties(dto, product, "id", "disposerId", "createTime");
        productMapper.updateById(product);
    }

    /**
     * 删除再生产品（软删除）
     * <p>
     * 将产品状态设为下架（status=0），不物理删除数据库记录。
     *
     * @param productId 产品ID
     * @throws BusinessException 如果产品不存在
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
        product.setStatus(0); // 下架
        productMapper.updateById(product);
    }
}
