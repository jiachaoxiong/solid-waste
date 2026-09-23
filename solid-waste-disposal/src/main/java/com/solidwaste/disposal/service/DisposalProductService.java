package com.solidwaste.disposal.service;

import com.solidwaste.disposal.dto.DisposalProductDTO;
import com.solidwaste.disposal.entity.DisposalProduct;

import java.util.List;

/**
 * 再生产品服务接口
 * <p>
 * 管理处置企业通过固废资源化利用生产的再生产品，支持产品的增删改查。
 * <p>
 * <b>身份约定（最易踩坑处）</b>：本接口的方法参数并不统一 ——
 * {@code listByDisposer} / {@code add} 收的是<b>处置企业ID</b>（企业表主键），
 * 而 {@code update} / {@code delete} 收的是<b>当前登录用户ID</b>（JWT 中的 userId）。
 * 实现层会用后者反查企业ID来做归属校验；传错类型不会抛类型错误，
 * 但会「查不到数据」或直接被判 403，排查时先确认参数语义。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li>列表查询固定只返回「上架（status=1）」的产品；</li>
 *   <li>删除是<b>软删除</b>（status=0），记录保留以便追溯；</li>
 *   <li>所有按产品ID发起的写操作都会先查实体、再校验归属，最后才落库，
 *       归属校验是防越权改他人企业产品的唯一屏障。</li>
 * </ul>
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
     * <p>
     * 注意：{@code disposerId} 必须是<b>企业ID</b>；误传用户ID不会报错，
     * 但会写入一条归属于「不存在企业」的脏数据，且该产品从此再也无法被任何企业查到或修改。
     *
     * @param disposerId 处置企业ID
     * @param dto        产品信息，包含名称、描述、原料来源
     */
    void add(Long disposerId, DisposalProductDTO dto);

    /**
     * 修改再生产品
     * <p>
     * 只有产品所属企业的登录用户才能修改。
     * <p>
     * 注意：{@code disposerUserId} 是<b>用户ID</b>（不是企业ID）；
     * 更新采用「按属性拷贝 + 忽略 id/disposerId/createTime」，因此请求体里塞入的归属字段无效。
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
     * <p>
     * 注意：{@code disposerUserId} 同样是<b>用户ID</b>；删除后产品只是下架，
     * 若需要重新上架，目前没有提供对应接口，需要直接操作数据库或扩展本接口。
     *
     * @param productId      产品ID
     * @param disposerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @throws BusinessException 如果产品不存在或无权操作
     */
    void delete(Long productId, Long disposerUserId);
}
