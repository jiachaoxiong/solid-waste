package com.gkzy.solidwaste.disposal.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.common.BusinessException;
import com.gkzy.solidwaste.disposal.dto.DisposalProductDTO;
import com.gkzy.solidwaste.disposal.entity.DisposalProduct;
import com.gkzy.solidwaste.disposal.mapper.DisposalProductMapper;
import com.gkzy.solidwaste.disposal.service.DisposalProductService;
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

    @Override
    public List<DisposalProduct> listByDisposer(Long disposerId) {
        return productMapper.selectList(
                new LambdaQueryWrapper<DisposalProduct>()
                        .eq(DisposalProduct::getDisposerId, disposerId)
                        .eq(DisposalProduct::getStatus, 1)
                        .orderByDesc(DisposalProduct::getCreateTime));
    }

    @Override
    @Transactional
    public void add(Long disposerId, DisposalProductDTO dto) {
        DisposalProduct product = new DisposalProduct();
        BeanUtil.copyProperties(dto, product);
        product.setDisposerId(disposerId);
        product.setStatus(1);
        productMapper.insert(product);
    }

    @Override
    @Transactional
    public void update(Long productId, DisposalProductDTO dto) {
        DisposalProduct product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException("产品不存在");
        }
        BeanUtil.copyProperties(dto, product, "id", "disposerId", "createTime");
        productMapper.updateById(product);
    }

    @Override
    @Transactional
    public void delete(Long productId) {
        DisposalProduct product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException("产品不存在");
        }
        product.setStatus(0);
        productMapper.updateById(product);
    }
}
