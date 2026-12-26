package com.solidwaste.waste.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.common.enums.CityGeoEnum;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.waste.dto.WasteDetailVO;
import com.solidwaste.waste.dto.WastePublishDTO;
import com.solidwaste.waste.dto.WasteQueryDTO;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import com.solidwaste.waste.service.WasteService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 固废信息服务实现
 * ★ 通过索引优化和SQL重构解决复杂关联查询性能问题
 * <p>
 * 本类承载固废模块的全部写操作（发布 / 修改 / 下架）与多维筛选查询，
 * 是产生企业端管理与公开市场的共同数据出口。
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>两种ID不能混用</b>：形参 {@code producerUserId} 是 JWT 中的<b>用户ID</b>，
 *       而 {@code t_waste_info.producer_id} 存的是<b>企业ID</b>。每次鉴权都要先用
 *       {@code ProducerEnterpriseMapper} 完成 userId → 企业ID 换算再比对；
 *       直接拿 userId 与 producer_id 比较永远不会相等，会表现为
 *       「明明是自己发布的固废，却提示无权操作」。</li>
 *   <li><b>状态取值</b>：1-待处置、2-处置中、3-已处置、0-已下架，与
 *       {@code WasteStatusEnum} 一一对应（注意 OFFLINE=0，与枚举声明顺序无关）。
 *       方法体内直接出现的 1 / 0 就是这两个状态码，修改时建议改用枚举常量而非字面量。</li>
 *   <li><b>查询条件拼装顺序</b>：状态 → 分类 → 关键词 → 城市 → 危害等级 → 排序，
 *       与 {@code t_waste_info} 的索引（idx_status、idx_category、idx_publish_time）对齐，
 *       目的是尽量命中索引；调整顺序前请先确认执行计划。</li>
 *   <li><b>分类的父子展开</b>：当筛选用的分类是<b>一级分类</b>（parentId=0）时，
 *       先查出它的全部直接子分类，再用 {@code IN} 一并过滤；只展开一层，不递归到孙级。</li>
 *   <li><b>逻辑删除</b>：实体基类带 {@code @TableLogic}（配置见 application.yml），
 *       本类使用的 selectById / selectList / selectPage 都会自动过滤已删除数据，
 *       不需要（也不应）手写 {@code deleted = 0} 条件。</li>
 *   <li><b>无状态单例</b>：依赖由构造器注入且全部为 final，本类不持有可变状态，可并发安全调用；
 *       请勿新增实例字段来缓存数据。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>{@link #update} 与 {@link #offline} <b>只校验归属、不校验固废状态</b>：
 *       已被接单（status=2）甚至已处置（status=3）的固废仍可被修改或下架，
 *       会让在途的处置订单指向已变更或已下架的数据；接口层也没有兜底校验。</li>
 *   <li>{@link #queryList} <b>不做分页参数校验</b>，page/size 必须由 Controller 经
 *       {@code PageUtils} 归一化后传入，否则可能拼出超大 LIMIT 拖垮数据库。</li>
 *   <li>{@link #queryList} 中 {@code WasteQueryDTO.producerId} 与 {@code region} <b>不参与过滤</b>，
 *       它们只是为兼容旧前端参数而保留的字段。</li>
 *   <li>列表与详情回填企业信息时是<b>逐条按需查询</b>（N+1），
 *       分页 size 越大数据库往返次数越多；优化方向是批量查询而非调大上限。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class WasteServiceImpl implements WasteService {

    private final WasteInfoMapper wasteInfoMapper;
    private final WasteCategoryMapper categoryMapper;
    private final ProducerEnterpriseMapper producerEnterpriseMapper;

    /**
     * 校验固废归属 —— 只允许操作本企业发布的固废
     * <p>
     * waste_info.producer_id 存的是<b>企业ID</b>，而 JWT 中只有 userId，需先转换再比对；
     * 这是修复「按路径 id 越权修改/下架他人固废」的关键校验。
     * <p>
     * <b>注意</b>：{@code producerUserId} 为 null（未登录/匿名）时直接判为越权；
     * 用户没有企业信息同样按越权处理，两种情况返回同一条提示。
     *
     * @param wasteInfo      固废实体
     * @param producerUserId 当前登录用户ID（来自 JWT）
     * @throws BusinessException 无权操作时抛出 403
     */
    private void assertWasteOwner(WasteInfo wasteInfo, Long producerUserId) {
        // 先把用户ID 换算成企业ID：waste_info.producer_id 存的是企业ID，不能与 userId 直接比较
        ProducerEnterprise enterprise = producerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, producerUserId));
        // 两种失败情形合并为同一条提示："该用户没有企业" 与 "固废属于别的企业" 对外不可区分，
        // 避免攻击者通过报错差异探测某条固废是否存在、属于谁
        if (enterprise == null || !enterprise.getId().equals(wasteInfo.getProducerId())) {
            throw new BusinessException(403, "无权操作此固废信息");
        }
    }

    /**
     * 发布固废信息
     * <p>
     * 将DTO属性复制到实体，设置生产者ID、初始状态为「待处置」（status=1），
     * 记录发布时间后插入数据库。使用事务保证数据一致性。
     * <p>
     * <b>注意</b>：{@code producerId} 必须是<b>企业ID</b>（由 Controller 依据 JWT 身份换算后传入）。
     * 归属信息完全取自服务端，DTO 中没有该字段，因此客户端无法伪造发布主体。
     * <p>
     * <b>注意</b>：status 与 publishTime 由本方法强制覆盖，不接受调用方指定；
     * 而 create_time / update_time / created_by / updated_by 由
     * {@code AuditMetaObjectHandler} 自动填充，本方法不应设置。
     * <p>
     * <b>注意</b>：本方法<b>不校验</b> categoryId 是否真实存在，也不校验 quantity 是否为正数 ——
     * 只有 DTO 上的 {@code @NotNull/@NotBlank} 在接口入口生效，业务一致性需另行补充。
     *
     * @param producerId 产生企业ID
     * @param dto        固废发布请求
     */
    @Override
    @Transactional
    public void publish(Long producerId, WastePublishDTO dto) {
        // ★ 审核状态校验：未通过审核的企业不得发布固废（此前完全不看 auditStatus，
        //   入驻审核形同虚设 —— 任何刚注册的企业都能直接往市场投放固废）
        assertProducerApproved(producerId);

        WasteInfo wasteInfo = new WasteInfo();
        // DTO 与实体同名字段反射拷贝；DTO 中不含 producerId/status/publishTime，所以随后必须显式补齐
        // 坐标单独处理（见 applyCoordinates），因此先排除、避免"拷贝成 null 再推导"的隐式依赖
        BeanUtil.copyProperties(dto, wasteInfo, "longitude", "latitude");
        // 归属取自服务端换算结果而不是客户端入参 —— 这是防止冒用他人企业名义发布固废的关键
        wasteInfo.setProducerId(producerId);
        wasteInfo.setStatus(1); // 待处置
        wasteInfo.setPublishTime(LocalDateTime.now());
        applyCoordinates(wasteInfo, dto, null, null);
        // 本方法只有一条写语句，@Transactional 在此并非必需，保留是为与同类写方法保持一致、便于后续扩展
        wasteInfoMapper.insert(wasteInfo);
    }

    /**
     * 校验产生企业已通过入驻审核
     * <p>
     * <b>为什么需要它</b>：修复前 {@code auditStatus} 只在管理端审核与列表筛选中使用，
     * 业务链路<b>完全不看它</b> —— 待审核(0) 甚至已驳回(2) 的企业都能发布固废，
     * 「企业入驻审核」这一环在业务上等于不存在。
     * <p>
     * <b>判定口径</b>：统一走 {@link AuditStatusEnum#isApproved}。
     * {@code null} 与枚举外的值一律判为「未通过」—— 该列没有数据库默认值，
     * 历史数据可能为 NULL，判为未通过是安全的一侧（宁可让它去补审核）。
     * <p>
     * <b>注意</b>：本方法只校验发布资格，<b>不校验</b>企业是否存在 ——
     * 企业不存在时 {@code producerId} 指向空记录，同样返回未通过，提示文案统一为「未通过审核」。
     *
     * @param producerId 产生企业ID
     * @throws BusinessException 企业未通过审核（403）
     */
    private void assertProducerApproved(Long producerId) {
        ProducerEnterprise enterprise = producerEnterpriseMapper.selectById(producerId);
        if (enterprise == null || !AuditStatusEnum.isApproved(enterprise.getAuditStatus())) {
            throw new BusinessException(403, "企业尚未通过入驻审核，暂不能发布固废");
        }
    }

    /**
     * 修改固废信息
     * <p>
     * 先校验固废是否存在，再将DTO属性复制到实体（忽略id、producerId、createTime、status、publishTime等不可修改字段），
     * 最后更新数据库。
     * <p>
     * <b>注意</b>：本方法<b>只校验归属，不校验固废状态</b> —— 处于「处置中(2)」甚至「已处置(3)」的
     * 固废一样能被修改成功，方法本身没有「仅未接单可改」的约束。
     * <p>
     * <b>注意</b>：{@code copyProperties} 会把 DTO 中的 null 一并写入实体，但后续的
     * {@code updateById} 采用 MyBatis-Plus 默认的<b>非空更新策略</b>（未配置 update-strategy 覆盖），
     * 为 null 的字段不会出现在 SET 子句中。结果是：只想改某几个字段可以只传这几个字段，
     * 但<b>无法把字段清空为 null</b> —— 那需要改用 UpdateWrapper 显式 {@code set}。
     * <p>
     * <b>注意</b>：下架与状态流转不受本方法影响（status 在忽略列表中），
     * 想改状态必须走 {@link #offline} 或处置订单流程。
     *
     * @param wasteId 固废信息ID
     * @param producerUserId 当前登录用户ID（来自 JWT），用于归属校验，为 null 时判为越权
     * @param dto     修改后的固废信息
     * @throws BusinessException 如果固废信息不存在
     * @throws BusinessException 如果该固废不属于当前用户对应的企业（code=403）
     */
    @Override
    @Transactional
    public void update(Long wasteId, Long producerUserId, WastePublishDTO dto) {
        WasteInfo wasteInfo = wasteInfoMapper.selectById(wasteId);
        // 先判存在再判归属：不存在时返回「不存在」，与"无权操作"分开，便于前端区分错误类型
        if (wasteInfo == null) {
            throw new BusinessException("固废信息不存在");
        }
        // 注意：此处只校验归属、不校验状态 —— 已接单/已处置的固废同样允许修改
        // 归属校验：只能修改本企业发布的固废
        assertWasteOwner(wasteInfo, producerUserId);
        // 忽略不可修改字段：id、producerId、createTime、status、publishTime
        // 这些字段决定数据归属与生命周期，必须由服务端流程控制，不能由客户端请求体覆盖
        // 坐标也从拷贝中排除：表单里根本没有经纬度输入框，交给 copyProperties 会把库中原值冲成 null
        BigDecimal originLng = wasteInfo.getLongitude();
        BigDecimal originLat = wasteInfo.getLatitude();
        BeanUtil.copyProperties(dto, wasteInfo, "id", "producerId", "createTime", "status", "publishTime",
                "longitude", "latitude");
        applyCoordinates(wasteInfo, dto, originLng, originLat);
        wasteInfoMapper.updateById(wasteInfo);
    }

    /**
     * 补齐固废的经纬度 —— 前端没有录入坐标的输入框，只能由服务端推导
     * <p>
     * <b>优先级：DTO 显式传入 &gt; 库中原值 &gt; 产生企业的坐标 &gt; 产生企业所在城市的中心点。</b>
     * <p>
     * 为什么取"产生企业"而不是"所在城市"：种子数据里固废坐标本来就≈其产生企业的坐标
     * （同一厂区，只有数百米级偏移），这是既有约定而不是本方法新造的口径。
     * 取企业坐标还能顺带继承将来更精确的厂址坐标。
     * <p>
     * <b>为什么必须保留原值</b>：{@link CityGeoEnum} 给出的是城市中心点，同城起终点会算出 0 公里。
     * 它只能填补空缺，绝不能把已有的精确坐标降级成城市中心点。
     *
     * @param target    待落库的固废实体（坐标字段已被排除在 copyProperties 之外）
     * @param dto       请求体，用于识别调用方是否显式指定了坐标
     * @param originLng 更新场景下库中的原经度（新建时为 null）
     * @param originLat 更新场景下库中的原纬度（新建时为 null）
     */
    private void applyCoordinates(WasteInfo target, WastePublishDTO dto,
                                  BigDecimal originLng, BigDecimal originLat) {
        BigDecimal lng = dto.getLongitude() != null ? dto.getLongitude() : originLng;
        BigDecimal lat = dto.getLatitude() != null ? dto.getLatitude() : originLat;

        // 缺任意一个都视为"没有坐标"：经纬度必须成对
        if (lng == null || lat == null) {
            ProducerEnterprise producer = producerEnterpriseMapper.selectById(target.getProducerId());
            if (producer != null && producer.getLongitude() != null && producer.getLatitude() != null) {
                lng = producer.getLongitude();
                lat = producer.getLatitude();
            } else if (producer != null) {
                // 企业自己也是老数据（坐标为空）时，退到企业所在城市的中心点
                CityGeoEnum geo = CityGeoEnum.resolve(producer.getCity());
                if (geo != null) {
                    lng = geo.getLongitude();
                    lat = geo.getLatitude();
                }
            }
        }

        target.setLongitude(lng);
        target.setLatitude(lat);
    }

    /**
     * 下架固废信息
     * <p>
     * 将固废状态设为「已下架」（status=0），下架后不再在公开市场展示。
     * <p>
     * <b>注意</b>：本方法<b>只校验归属，不校验当前状态</b> —— 处于「处置中(2)」「已处置(3)」的固废
     * 也会被直接置为 0，可能让在途的处置订单指向一条已下架固废；如需保护在途交易请在此补校验。
     * <p>
     * <b>注意</b>：下架是<b>状态置 0</b>而不是逻辑删除，记录仍留在表中，
     * 公开详情接口仍能查到；同时也没有「重新上架」的方法，下架后只能改库恢复。
     *
     * @param wasteId 固废信息ID
     * @param producerUserId 当前登录用户ID（来自 JWT），用于归属校验，为 null 时判为越权
     * @throws BusinessException 如果固废信息不存在
     * @throws BusinessException 如果该固废不属于当前用户对应的企业（code=403）
     */
    @Override
    @Transactional
    public void offline(Long wasteId, Long producerUserId) {
        WasteInfo wasteInfo = wasteInfoMapper.selectById(wasteId);
        if (wasteInfo == null) {
            throw new BusinessException("固废信息不存在");
        }
        // 归属校验：只能下架本企业发布的固废
        assertWasteOwner(wasteInfo, producerUserId);
        // 置 0 即「已下架」：公开列表按 status=1 过滤，因此下架后自然不会出现在市场列表中
        wasteInfo.setStatus(0); // 已下架
        wasteInfoMapper.updateById(wasteInfo);
    }

    /**
     * 分页查询固废列表（多维筛选）
     * <p>
     * ★ 核心查询方法，利用数据库索引优化性能：
     * <ul>
     *   <li>idx_status：按状态筛选（主索引）</li>
     *   <li>idx_category：按分类筛选，父级分类自动展开包含所有子分类</li>
     *   <li>idx_publish_time：按发布时间倒序排列</li>
     * </ul>
     * 查询结果自动填充关联的产生企业信息和分类名称。
     * <p>
     * <b>注意</b>：page/size <b>不做任何校验</b>，必须由 Controller 用 {@code PageUtils} 归一化后传入；
     * 本方法会直接把它们交给 MyBatis-Plus 构造 LIMIT，超大 size 会带来大范围扫描与内存压力。
     * <p>
     * <b>注意</b>：{@code query.producerId} 与 {@code query.region} <b>未参与条件拼装</b>，
     * 传入不会生效也不会报错。
     * <p>
     * <b>注意</b>：城市条件走「先查企业ID、再用 IN 过滤固废」的两段式查询；
     * 若该城市下没有任何企业，会直接短路返回空分页结果，连固废分页查询都不会执行。
     * <p>
     * <b>注意</b>：结果的可见范围完全取决于入参 —— 不传 status 时，已下架（0）与已处置（3）
     * 的固废都会混在列表里返回；公开接口是靠
     * {@code WasteController#publicList} 强制 {@code setStatus(1)} 来收敛的。
     * <p>
     * <b>注意</b>：无匹配数据时返回的 {@code records} 是空列表而<b>不是 null</b>，前端可直接遍历。
     *
     * @param query 查询条件，包含分页参数和多维筛选条件
     * @return 分页结果，WasteDetailVO包含固废详情及关联的企业和分类信息
     */
    @Override
    public PageResult<WasteDetailVO> queryList(WasteQueryDTO query) {
        // 构建查询条件（按索引顺序编写WHERE，使用覆盖索引避免回表）
        LambdaQueryWrapper<WasteInfo> wrapper = new LambdaQueryWrapper<>();
        // 注意：入参 producerId / region 不参与条件拼装（仅为兼容旧前端保留），不要误以为传了就会过滤
        // idx_status 索引
        if (query.getStatus() != null) {
            wrapper.eq(WasteInfo::getStatus, query.getStatus());
        }
        // idx_category 索引 — 父级分类自动包含所有子分类
        if (query.getCategoryId() != null) {
            WasteCategory category = categoryMapper.selectById(query.getCategoryId());
            if (category != null && category.getParentId() == 0) {
                // 是父级分类，查询所有子分类ID并一起作为筛选条件
                List<Long> categoryIds = new java.util.ArrayList<>();
                categoryIds.add(category.getId());
                List<WasteCategory> children = categoryMapper.selectList(
                        new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, category.getId()));
                children.forEach(child -> categoryIds.add(child.getId()));
                wrapper.in(WasteInfo::getCategoryId, categoryIds);
            } else {
                wrapper.eq(WasteInfo::getCategoryId, query.getCategoryId());
            }
        }
        // 关键词搜索：同时匹配固废名称和产生企业名称
        // keyword 为空时回退到 wasteName：两者语义相同，优先 keyword 是为兼容前端字段改名
        String searchKeyword = StringUtils.hasText(query.getKeyword()) ? query.getKeyword() : query.getWasteName();
        if (StringUtils.hasText(searchKeyword)) {
            // 先查出名称匹配的企业ID
            List<ProducerEnterprise> matchedProducers = producerEnterpriseMapper.selectList(
                    new LambdaQueryWrapper<ProducerEnterprise>()
                            .like(ProducerEnterprise::getEnterpriseName, searchKeyword));
            List<Long> matchedProducerIds = matchedProducers.stream()
                    .map(ProducerEnterprise::getId)
                    .collect(Collectors.toList());
            // 固废名 LIKE 或 企业ID IN
            wrapper.and(w -> {
                w.like(WasteInfo::getWasteName, searchKeyword);
                if (!matchedProducerIds.isEmpty()) {
                    w.or().in(WasteInfo::getProducerId, matchedProducerIds);
                }
            });
        }
        // 城市筛选：通过产生企业所在城市过滤
        if (StringUtils.hasText(query.getCity())) {
            List<ProducerEnterprise> cityProducers = producerEnterpriseMapper.selectList(
                    new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getCity, query.getCity()));
            if (cityProducers.isEmpty()) {
                // 没有匹配的城市企业，直接返回空
                return PageResult.of(0, query.getPage(), query.getSize(), List.of());
            }
            List<Long> producerIds = cityProducers.stream()
                    .map(ProducerEnterprise::getId)
                    .collect(Collectors.toList());
            wrapper.in(WasteInfo::getProducerId, producerIds);
        }
        // 危害等级筛选
        // 该列无索引，且是固废表自身字段，直接等值匹配；排在带索引的条件之后以免干扰索引选择
        if (query.getHazardLevel() != null) {
            wrapper.eq(WasteInfo::getHazardLevel, query.getHazardLevel());
        }
        // 按发布时间倒序（idx_publish_time索引）
        wrapper.orderByDesc(WasteInfo::getPublishTime);

        // 分页参数假定已由 Controller 用 PageUtils 归一化；此处不做上限校验，直接透传给 MyBatis-Plus
        Page<WasteInfo> page = new Page<>(query.getPage(), query.getSize());
        Page<WasteInfo> resultPage = wasteInfoMapper.selectPage(page, wrapper);

        // 转换为VO（含分类名称、企业名称、所在城市）
        // 逐条回填关联信息：每条固废各查一次分类表与企业表（N+1），数据量大时应改为批量查询
        List<WasteDetailVO> voList = resultPage.getRecords().stream().map(waste -> {
            WasteDetailVO vo = new WasteDetailVO();
            BeanUtil.copyProperties(waste, vo);
            // 填充分类名称
            // 分类可能已被逻辑删除，此时 category 为 null，分类名称保持为空而不报错
            WasteCategory category = categoryMapper.selectById(waste.getCategoryId());
            if (category != null) {
                vo.setCategoryName(category.getCategoryName());
            }
            // 填充企业名称和所在城市
            if (waste.getProducerId() != null) {
                ProducerEnterprise enterprise = producerEnterpriseMapper.selectById(waste.getProducerId());
                if (enterprise != null) {
                    vo.setProducerName(enterprise.getEnterpriseName());
                    vo.setEnterpriseName(enterprise.getEnterpriseName());
                    vo.setEnterpriseId(enterprise.getId());
                    vo.setEnterpriseCity(enterprise.getCity());
                    vo.setCreditCode(enterprise.getCreditCode());
                    vo.setEnterpriseAddress(enterprise.getAddress());
                    vo.setContactPhone(enterprise.getContactPhone());
                }
            }
            return vo;
        }).collect(Collectors.toList());

        return PageResult.of(resultPage.getTotal(), query.getPage(), query.getSize(), voList);
    }

    /**
     * 查询固废详情
     * <p>
     * 根据固废ID查询完整信息，自动填充关联的产生企业信息（名称、地址、电话、城市、信用代码）
     * 和固废分类名称。
     * <p>
     * <b>注意</b>：本方法<b>不校验固废状态</b>，已下架（status=0）的固废同样会被正常返回；
     * 公开详情接口没有鉴权，等于下架后仍可通过 URL 枚举查看详情。
     * <p>
     * <b>注意</b>：只有「固废不存在」会抛异常；企业或分类查不到（被逻辑删除、producerId 为空）
     * 时对应字段静默留空，调用方需做空值兜底。
     *
     * @param wasteId 固废信息ID
     * @return 固废详情VO，包含企业和分类关联信息
     * @throws BusinessException 如果固废信息不存在
     */
    @Override
    public WasteDetailVO getDetail(Long wasteId) {
        // 查询固废基础信息
        WasteInfo wasteInfo = wasteInfoMapper.selectById(wasteId);
        if (wasteInfo == null) {
            throw new BusinessException("固废信息不存在");
        }
        return toDetailVO(wasteInfo);
    }

    /**
     * 固废实体 → 详情VO（补齐分类名称与企业信息）
     * <p>
     * 抽出来供 {@link #getDetail(Long)} 与 {@link #queryByProducer} 共用 ——
     * 列表页需要 {@code categoryName}，两处必须保持同一套填充规则，
     * 否则会出现"详情有分类名、列表没有"这类不一致。
     * <p>
     * <b>注意（N+1 查询）</b>：每行都会各查一次分类与企业。分页大小上限 100，
     * 最坏情况约 200 次单行查询；当前数据量下可接受，量级上来后应改为联表或批量查询。
     * <p>
     * <b>注意（静默留空）</b>：分类或企业被逻辑删除、{@code producerId} 为空时，
     * 对应字段保持 null 而不是抛异常 —— 历史脏数据不应让整个列表接口失败。
     *
     * @param wasteInfo 固废实体，不可为 null
     * @return 填充好的详情VO（企业/分类查不到时相应字段为 null）
     */
    private WasteDetailVO toDetailVO(WasteInfo wasteInfo) {
        WasteDetailVO vo = new WasteDetailVO();
        // 实体 → VO 的字段拷贝：VO 继承自实体，因此 id/status/producerId 等业务字段会一并复制
        BeanUtil.copyProperties(wasteInfo, vo);
        // 填充分类名称
        // 分类被逻辑删除时 category 为 null，此处静默跳过，分类名称留空而不是抛错
        WasteCategory category = categoryMapper.selectById(wasteInfo.getCategoryId());
        if (category != null) {
            vo.setCategoryName(category.getCategoryName());
        }
        // 填充企业名称、地址、城市、联系电话等企业信息
        // 先判 producerId 非空：历史或异常数据可能没有归属企业，用 null 主键查询没有意义；
        // 企业被逻辑删除时查到 null，此处同样静默跳过，企业相关字段留空
        if (wasteInfo.getProducerId() != null) {
            ProducerEnterprise enterprise = producerEnterpriseMapper.selectById(wasteInfo.getProducerId());
            if (enterprise != null) {
                vo.setProducerName(enterprise.getEnterpriseName());
                vo.setEnterpriseName(enterprise.getEnterpriseName());
                vo.setEnterpriseId(enterprise.getId());
                vo.setEnterpriseCity(enterprise.getCity());
                vo.setCreditCode(enterprise.getCreditCode());
                vo.setEnterpriseAddress(enterprise.getAddress());
                vo.setContactPhone(enterprise.getContactPhone());
            }
        }
        return vo;
    }

    /**
     * 查询指定产生企业的固废列表（分页）
     * <p>
     * 排除已下架的固废（status != 0），按发布时间倒序排列。
     * 用于产生企业后台管理自己的固废列表。
     * <p>
     * <b>注意</b>：{@code producerId} 是<b>企业ID</b>而不是用户ID，由 Controller 依据登录身份换算得到；
     * 若误传 JWT 里的 userId，会安静地查出空列表（不报错）。
     * <p>
     * <b>注意</b>：过滤条件是 {@code status != 0}，因此「已处置(3)」的历史固废仍会留在列表中，
     * 只有主动下架的才被排除；若前端只想要在架数据，需在调用侧另行过滤。
     * <p>
     * <b>注意</b>：page/size 需调用方预先归一化。返回的是 {@link WasteDetailVO} 而不是实体 ——
     * 列表页要展示「分类」列，而实体里只有 {@code categoryId}、没有分类名称；
     * 曾经返回实体导致该列在前端永远读不到值（前端读 {@code categoryName} 恒为 undefined）。
     *
     * @param producerId 产生企业ID
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果，元素为带分类名与企业信息的 VO
     */
    @Override
    public PageResult<WasteDetailVO> queryByProducer(Long producerId, Integer page, Integer size) {
        Page<WasteInfo> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<WasteInfo> wrapper = new LambdaQueryWrapper<>();
        // ne(status, 0) 用于排除已下架；注意已处置(3) 的记录仍会出现在结果中
        wrapper.eq(WasteInfo::getProducerId, producerId)
               .ne(WasteInfo::getStatus, 0)  // 排除已下架的固废（status=0）
               .orderByDesc(WasteInfo::getPublishTime);
        Page<WasteInfo> resultPage = wasteInfoMapper.selectPage(pageParam, wrapper);
        // 逐行补齐分类名/企业信息（见 toDetailVO 的 N+1 说明）
        List<WasteDetailVO> records = resultPage.getRecords().stream()
                .map(this::toDetailVO)
                .collect(Collectors.toList());
        return PageResult.of(resultPage.getTotal(), page, size, records);
    }
}
