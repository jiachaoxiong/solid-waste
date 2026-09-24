package com.solidwaste.waste.service;

import com.solidwaste.common.PageResult;
import com.solidwaste.waste.dto.WasteDetailVO;
import com.solidwaste.waste.dto.WastePublishDTO;
import com.solidwaste.waste.dto.WasteQueryDTO;
import com.solidwaste.waste.entity.WasteInfo;

/**
 * 固废信息服务接口
 * <p>
 * 定义固废信息的核心业务操作，包括：
 * <ul>
 *   <li>固废生命周期管理：发布、修改、下架</li>
 *   <li>多维筛选查询：支持按名称、分类、城市、危害等级等条件筛选</li>
 *   <li>关联数据填充：自动关联产生企业信息和分类信息</li>
 * </ul>
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>两种ID不能混用</b>：形参名以 {@code UserId} 结尾的是 JWT 里的<b>用户ID</b>
 *       （用于归属鉴权），而以 {@code producerId} 命名的是<b>企业ID</b>
 *       （对应 {@code t_waste_info.producer_id}）。实现类内部会先把 userId 换算成企业ID 再比对，
 *       调用方切勿把两者对调传入，否则会表现为「永远无权操作」。</li>
 *   <li><b>归属校验在服务层完成</b>：修改、下架都基于方法参数中的用户身份校验固废归属，
 *       不信任客户端传入的归属信息，越权时抛 403 业务异常（HTTP 状态仍为 200，前端按业务码判断）。</li>
 *   <li><b>状态取值</b>：1-待处置、2-处置中、3-已处置、0-已下架，与
 *       {@code WasteStatusEnum} 一一对应；本接口不提供直接改状态的方法，
 *       状态流转由发布、下架以及处置订单流程各自驱动。</li>
 *   <li><b>分页参数需外部归一化</b>：{@link #queryByProducer} 的 page/size 由 Controller
 *       经 {@code PageUtils} 处理后传入，本接口的实现不做二次校验。</li>
 *   <li><b>实现类无状态</b>：由 Spring 以单例注入，可并发安全调用。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>接口注释中「尚未被处置企业接单」「下架后不在市场展示」等描述是<b>业务意图</b>，
 *       具体实现程度有差异（例如修改方法目前并不校验固废状态），
 *       判断真实行为请以实现类为准，不要只依赖本接口注释。</li>
 *   <li>查询类方法返回的 {@link WasteDetailVO} 中，企业名称、分类名称可能为 null
 *       （关联数据被逻辑删除时），调用方需做空值兜底。</li>
 * </ul>
 *
 * @author solid-waste
 */
public interface WasteService {

    /**
     * 产生企业发布固废信息
     * <p>
     * 将固废信息发布到平台，自动设置状态为「待处置」并记录发布时间。
     * <p>
     * <b>注意</b>：{@code producerId} 是<b>产生企业ID</b>而不是用户ID，由 Controller 依据当前登录身份
     * 换算后传入，客户端无法指定；实现类还会强制覆盖 status 与 publishTime，
     * 因此 DTO 中即使传入同名字段也不会生效。
     * <p>
     * <b>注意</b>：本方法<b>不校验</b> categoryId 是否真实存在，也不校验 quantity 是否为正数，
     * 这些一致性只能依赖 DTO 上的校验注解与库表约束。
     *
     * @param producerId 产生企业ID
     * @param dto        固废发布请求，包含名称、分类、数量、存放位置等
     */
    void publish(Long producerId, WastePublishDTO dto);

    /**
     * 产生企业修改固废信息
     * <p>
     * 仅允许修改<b>本企业发布</b>且尚未被处置企业接单的固废。
     * <p>
     * <b>注意</b>：实现类当前<b>只校验归属、不校验固废状态</b> —— 已被接单（status=2）甚至
     * 已处置（status=3）的固废同样能被本企业修改成功。上面的「尚未被接单」是业务意图而非当前行为，
     * 若确需锁定，请在实现类中补充状态判断。
     * <p>
     * <b>注意</b>：归属校验用的是<b>用户ID</b>（JWT 身份），实现内部再换算为企业ID；
     * 状态、归属、发布时间等字段不在 DTO 中，修改不会改变固废的生命周期状态。
     *
     * @param wasteId        固废信息ID
     * @param producerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @param dto            修改后的固废信息
     * @throws BusinessException 如果固废信息不存在或无权操作
     */
    void update(Long wasteId, Long producerUserId, WastePublishDTO dto);

    /**
     * 产生企业下架固废信息
     * <p>
     * 将固废状态设为「已下架」，下架后不在公开市场展示。仅允许下架本企业的固废。
     * <p>
     * <b>注意</b>：实现类<b>不校验固废当前状态</b>，处于「处置中(2)」的固废也能被直接下架，
     * 从而让在途的处置订单指向一条已下架固废；若需保护在途交易，应在实现类中拦截。
     * <p>
     * <b>注意</b>：下架只是把 status 置 0，记录并未删除也不会被逻辑删除，
     * 公开详情接口仍可查到该固废；重新上架目前没有对应接口。
     *
     * @param wasteId        固废信息ID
     * @param producerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @throws BusinessException 如果固废信息不存在或无权操作
     */
    void offline(Long wasteId, Long producerUserId);

    /**
     * 分页查询固废列表（多维筛选）
     * <p>
     * 支持按固废名称关键字、分类、危害等级、城市等多维度组合筛选。
     * 查询结果自动关联填充产生企业信息（名称、地址、电话）和分类名称。
     * 利用数据库索引（idx_status, idx_category, idx_publish_time）优化查询性能。
     * <p>
     * <b>注意</b>：page/size <b>必须</b>由调用方先经 {@code PageUtils} 归一化，
     * 本方法会直接把它们交给 MyBatis-Plus 构造 LIMIT，自身不做任何范围或上限校验。
     * <p>
     * <b>注意</b>：{@code producerId} 与 {@code region} 两个查询字段<b>未参与条件拼装</b>，
     * 传入不会生效也不会报错，排查「筛选无效」时先确认用的是哪个字段。
     * <p>
     * <b>注意</b>：城市筛选需要先按城市反查产生企业ID，若该城市下没有任何企业，
     * 实现会直接返回空分页结果（不执行固废分页查询）；条件越多，往返数据库的次数越多。
     *
     * @param query 查询条件，包含分页参数和筛选条件
     * @return 分页结果，包含WasteDetailVO（含企业和分类信息）
     */
    PageResult<WasteDetailVO> queryList(WasteQueryDTO query);

    /**
     * 查询固废详情
     * <p>
     * 根据固废ID获取完整信息，自动填充关联的产生企业名称、分类名称、所在城市等。
     * <p>
     * <b>注意</b>：本方法<b>不校验固废状态</b>，已下架（status=0）的固废同样能被查出并返回；
     * 而公开详情接口没有任何鉴权，等于下架后仍可通过 URL 枚举查看详情。
     * <p>
     * <b>注意</b>：只有「固废不存在」会抛 {@link BusinessException}；
     * 关联的企业或分类查不到时对应字段留空，不会抛错，调用方需做空值兜底。
     *
     * @param wasteId 固废信息ID
     * @return 固废详情VO
     * @throws BusinessException 如果固废信息不存在
     */
    WasteDetailVO getDetail(Long wasteId);

    /**
     * 查询指定产生企业的固废列表
     * <p>
     * 分页查询，排除已下架的固废，按发布时间倒序排列。
     *
     * <b>注意</b>：{@code producerId} 是<b>企业ID</b>（不是用户ID），由 Controller 依据登录身份换算得到，
     * 不能直接传 JWT 中的 userId，否则会查出空列表。
     * <p>
     * <b>注意</b>：过滤条件是 {@code status != 0}，因此「已处置(3)」的历史固废仍会出现在列表中，
     * 只有主动下架的才被排除。
     * <p>
     * <b>注意</b>：page/size 需调用方预先归一化。返回的是 {@link WasteDetailVO} 而非实体 ——
     * 列表页要展示「分类」列，而实体只有 {@code categoryId}、没有分类名称。
     *
     * @param producerId 产生企业ID
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果，元素为带 {@code categoryName} 与企业信息的 VO
     */
    PageResult<WasteDetailVO> queryByProducer(Long producerId, Integer page, Integer size);
}
