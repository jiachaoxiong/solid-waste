package com.solidwaste.disposal.service;

import com.solidwaste.disposal.dto.DisposalProductDTO;
import com.solidwaste.disposal.entity.DisposalProduct;

import java.util.List;

/**
 * 再生产品服务接口
 * <p>
 * 管理处置企业通过固废资源化利用生产的再生产品，支持产品的增删改查。
 *
 * @author solid-waste
 */
public interface DisposalProductService {

    /**
     * 查询处置企业的产品列表
     * <p>
     * 仅返回上架状态的产品，按创建时间倒序排列。
     *
     * @param disposerId 处置企业ID
     * @return 产品列表
     */
    List<DisposalProduct> listByDisposer(Long disposerId);

    /**
     * 新增再生产品
     * <p>
     * 新增后产品状态自动设为「上架」。
     *
     * @param disposerId 处置企业ID
     * @param dto        产品信息，包含名称、描述、原料来源
     */
    void add(Long disposerId, DisposalProductDTO dto);

    /**
     * 修改再生产品
     * <p>
     * 只有产品所属企业的登录用户才能修改。
     *
     * @param productId      产品ID
     * @param disposerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @param dto            修改后的产品信息
     * @throws BusinessException 如果产品不存在或无权操作
     */
    void update(Long productId, Long disposerUserId, DisposalProductDTO dto);

    /**
     * 删除再生产品（软删除，设置状态为下架）
     * <p>
     * 只有产品所属企业的登录用户才能删除。
     *
     * @param productId      产品ID
     * @param disposerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @throws BusinessException 如果产品不存在或无权操作
     */
    void delete(Long productId, Long disposerUserId);
}
