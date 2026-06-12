package com.gkzy.solidwaste.disposal.service;

import com.gkzy.solidwaste.disposal.dto.DisposalProductDTO;
import com.gkzy.solidwaste.disposal.entity.DisposalProduct;

import java.util.List;

/**
 * 再生产品服务接口
 */
public interface DisposalProductService {

    /** 查询处置企业的产品列表 */
    List<DisposalProduct> listByDisposer(Long disposerId);

    /** 新增产品 */
    void add(Long disposerId, DisposalProductDTO dto);

    /** 修改产品 */
    void update(Long productId, DisposalProductDTO dto);

    /** 删除产品 */
    void delete(Long productId);
}
