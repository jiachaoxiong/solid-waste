package com.solidwaste.disposal.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.common.enums.OrderStatusEnum;
import com.solidwaste.common.enums.WasteStatusEnum;
import com.solidwaste.common.util.OrderNoGenerator;
import com.solidwaste.disposal.dto.DisposalOrderVO;
import com.solidwaste.disposal.dto.DisposalPlanDTO;
import com.solidwaste.disposal.dto.MarketQueryDTO;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.disposal.service.DisposalService;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.waste.dto.WasteDetailVO;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 处置业务服务实现 ★★★ 核心实现类
 *
 * 对应简历中的职责：
 * 1. 使用 Spring Boot 实现固废的处置板块
 * 2. 包括固废企业信息、产品信息、固废信息的管理
 * 3. 使用 MySQL 存储业务数据，Redis 缓存提高查询速率并获取运输路线
 * 4. 针对固废信息、企业信息的复杂关联查询，通过索引优化与SQL语句重构进行优化
 * <p>
 * <b>核心设计约定</b>：
 * <ul>
 *   <li><b>两种ID不能混用</b>：形参名以 {@code userId} 结尾的是 JWT 中的<b>用户ID</b>；
 *       而订单表 t_disposal_order 的 producer_id / disposer_id 存的都是<b>企业ID</b>。
 *       因此每次鉴权都要先用对应的 Mapper 完成 userId → 企业ID 的换算，再与订单字段比对。</li>
 *   <li><b>并发控制</b>：接单（{@link #submitPlan}）不使用「先查再改」，而是用条件更新
 *       （{@code UPDATE ... WHERE status = 1}）把裁决权交给数据库行锁，
 *       影响行数为 0 即表示被其他企业抢先，直接失败，不会留下半成品订单。</li>
 *   <li><b>越权校验</b>：订单详情、取消订单、更新进度都在服务层校验订单归属，
 *       不信任客户端传入的任何ID。</li>
 *   <li><b>状态联动</b>：订单完成时把关联固废置为「已处置(3)」；订单取消时把固废恢复为
 *       「待处置(1)」，使其回到市场等待被再次接单。</li>
 * </ul>
 * <p>
 * <b>注意</b>：方法体内直接出现的 1 / 2 / 3 是固废状态码（对应 {@link WasteStatusEnum}：
 * 1待处置、2处置中、3已处置），订单状态码则统一使用 {@link OrderStatusEnum}，
 * 修改时不要漏改其中一处。
 * <p>
 * <b>注意</b>：{@link #updateProgress} 只做归属校验，<b>不校验状态流转顺序</b>，
 * 前端可以提交任意状态码，接口层也没有兜底。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DisposalServiceImpl implements DisposalService {

    private final WasteInfoMapper wasteInfoMapper;
    private final WasteCategoryMapper categoryMapper;
    private final DisposalOrderMapper orderMapper;
    private final ProducerEnterpriseMapper producerMapper;
    private final DisposerEnterpriseMapper disposerMapper;

    /**
     * 浏览固废市场（多维度筛选）
     * <p>
     * ★ 复杂关联查询优化：使用索引顺序构建WHERE条件，利用 waste_info 表的索引：
     * <ul>
     *   <li>idx_status：按状态筛选，只查询待处置固废</li>
     *   <li>idx_category：按分类筛选，父级分类自动展开包含所有子分类</li>
     *   <li>idx_publish_time：按发布时间倒序排列</li>
     * </ul>
     * 关键词搜索同时匹配固废名称和产生企业名称。
     *
     * <p>
     * 注意：查询条件中的 minQuantity / maxQuantity（数量区间）目前未参与过滤，传入不会生效；
     * 分页参数由 Controller 用 PageUtils 归一化后传入，本方法不再做二次校验。
     * <p>
     * 注意：分类、关键词、城市三个条件都可能先查一次企业/分类表再回查固废，
     * 因此筛选维度越多，往返数据库的次数越多 —— 这是「按条件取ID再 IN 查询」的固有代价。
     *
     * @param query 市场查询条件，包含分页参数和多维筛选
     * @return 分页结果，WasteDetailVO包含固废信息及关联企业信息
     */
    @Override
    public PageResult<WasteDetailVO> browseMarket(MarketQueryDTO query) {
        // ★ 复杂关联查询优化：使用索引顺序构建WHERE条件
        // waste_info表的索引：idx_category, idx_status, idx_publish_time
        LambdaQueryWrapper<WasteInfo> wrapper = new LambdaQueryWrapper<>();
        // 只查询待处置的固废（idx_status索引命中）
        wrapper.eq(WasteInfo::getStatus, 1);
        // 分类筛选（idx_category索引命中）— 父级分类自动包含所有子分类
        if (query.getCategoryId() != null) {
            WasteCategory category = categoryMapper.selectById(query.getCategoryId());
            if (category != null && category.getParentId() == 0) {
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
        if (StringUtils.hasText(query.getKeyword())) {
            List<ProducerEnterprise> matchedProducers = producerMapper.selectList(
                    new LambdaQueryWrapper<ProducerEnterprise>()
                            .like(ProducerEnterprise::getEnterpriseName, query.getKeyword()));
            List<Long> matchedProducerIds = matchedProducers.stream()
                    .map(ProducerEnterprise::getId)
                    .collect(Collectors.toList());
            wrapper.and(w -> {
                w.like(WasteInfo::getWasteName, query.getKeyword());
                if (!matchedProducerIds.isEmpty()) {
                    w.or().in(WasteInfo::getProducerId, matchedProducerIds);
                }
            });
        }
        // 危害等级筛选
        if (query.getHazardLevel() != null) {
            wrapper.eq(WasteInfo::getHazardLevel, query.getHazardLevel());
        }
        // 城市筛选：通过产生企业所在城市过滤
        if (StringUtils.hasText(query.getCity())) {
            List<ProducerEnterprise> cityProducers = producerMapper.selectList(
                    new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getCity, query.getCity()));
            if (cityProducers.isEmpty()) {
                return PageResult.of(0, query.getPage(), query.getSize(), List.of());
            }
            List<Long> producerIds = cityProducers.stream()
                    .map(ProducerEnterprise::getId)
                    .collect(Collectors.toList());
            wrapper.in(WasteInfo::getProducerId, producerIds);
        }
        // 按发布时间倒序（idx_publish_time索引）
        wrapper.orderByDesc(WasteInfo::getPublishTime);

        Page<WasteInfo> page = new Page<>(query.getPage(), query.getSize());
        Page<WasteInfo> resultPage = wasteInfoMapper.selectPage(page, wrapper);

        List<WasteDetailVO> voList = resultPage.getRecords().stream().map(waste -> {
            WasteDetailVO vo = new WasteDetailVO();
            BeanUtil.copyProperties(waste, vo);
            // 填充分类名称
            WasteCategory category = categoryMapper.selectById(waste.getCategoryId());
            if (category != null) {
                vo.setCategoryName(category.getCategoryName());
            }
            // 填充企业名称（按需查询，避免N+1可通过批量查询优化）
            ProducerEnterprise producer = producerMapper.selectById(waste.getProducerId());
            if (producer != null) {
                vo.setProducerName(producer.getEnterpriseName());
                vo.setEnterpriseName(producer.getEnterpriseName());
                vo.setEnterpriseId(producer.getId());
                vo.setEnterpriseCity(producer.getCity());
                vo.setCreditCode(producer.getCreditCode());
                vo.setEnterpriseAddress(producer.getAddress());
                vo.setContactPhone(producer.getContactPhone());
            }
            return vo;
        }).collect(Collectors.toList());

        return PageResult.of(resultPage.getTotal(), query.getPage(), query.getSize(), voList);
    }

    /**
     * 提交处置方案（创建处置订单）
     * <p>
     * 业务流程：
     * <ol>
     *   <li>校验固废是否存在且状态为「待处置」</li>
     *   <li>校验处置企业信息是否完善</li>
     *   <li>生成唯一订单编号（SW前缀+时间戳+随机数）</li>
     *   <li>创建处置订单（初始状态：待确认）</li>
     *   <li>更新固废状态为「处置中」，防止重复接单</li>
     * </ol>
     * 使用事务保证订单创建和固废状态更新的原子性。
     *
     * @param disposerId 处置企业用户ID
     * @param dto        处置方案，含处置方式、方案内容、报价、约定处置量
     * @return 生成的订单VO，含订单编号
     * @throws BusinessException 如果固废已失效或企业信息不完善
     */
    @Override
    @Transactional
    public DisposalOrderVO submitPlan(Long disposerId, DisposalPlanDTO dto) {
        // 查询固废信息，校验是否存在且仍可接单
        WasteInfo wasteInfo = wasteInfoMapper.selectById(dto.getWasteId());
        if (wasteInfo == null || wasteInfo.getStatus() != WasteStatusEnum.PUBLISHED.getCode()) {
            throw new BusinessException("该固废信息已失效或已被接单");
        }

        // 查询处置企业
        DisposerEnterprise disposer = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        if (disposer == null) {
            throw new BusinessException("请先完善企业信息");
        }
        // ★ 审核状态校验：未通过入驻审核的处置企业不得接单（此前完全不看 auditStatus）
        if (!AuditStatusEnum.isApproved(disposer.getAuditStatus())) {
            throw new BusinessException(403, "企业尚未通过入驻审核，暂不能接单");
        }

        // ★ 原子占用固废：条件更新（仅当仍为「待处置」时才置为「处置中」）
        //   由数据库对同一行的排他锁保证并发安全：
        //   两个处置企业并发提交时，只有一个能把 status 从 1 改成 2，另一个影响行数为 0 而失败。
        //   必须先占用、再创建订单 —— 抢不到的请求不会留下任何订单数据。
        int claimed = wasteInfoMapper.update(null, new LambdaUpdateWrapper<WasteInfo>()
                .eq(WasteInfo::getId, dto.getWasteId())
                .eq(WasteInfo::getStatus, WasteStatusEnum.PUBLISHED.getCode())
                .set(WasteInfo::getStatus, WasteStatusEnum.PROCESSING.getCode()));
        if (claimed == 0) {
            throw new BusinessException("该固废信息已被其他企业接单");
        }

        // 创建处置订单
        DisposalOrder order = new DisposalOrder();
        order.setOrderNo(OrderNoGenerator.generate());
        order.setWasteId(dto.getWasteId());
        // 产废方取自固废记录本身，而不是客户端传参，避免伪造交易对手
        order.setProducerId(wasteInfo.getProducerId());
        // 处置方使用换算后的企业ID（JWT 里只有 userId，不能直接落库）
        order.setDisposerId(disposer.getId());
        order.setPlanContent(dto.getPlanContent());
        order.setDisposalMethod(dto.getDisposalMethod());
        order.setTargetProduct(dto.getTargetProduct());
        order.setQuotedPrice(dto.getQuotedPrice());
        order.setAgreedQuantity(dto.getAgreedQuantity());
        // 下面两个是 V3 迁移新增的字段。
        // ⚠️ 本方法**逐个 setter 赋值**（不像别处用 BeanUtil.copyProperties），
        // 因此 DTO 每加一个字段，这里都必须同步补一行 —— 漏了不会报错，
        // 只会表现为"前端填了、DTO 也收到了、但库里没有值"。
        // 这一点是真实环境端到端验证时才发现的：契约测试只能保证 payload 与 DTO 一致，
        // 保证不了 DTO 到实体的这一步。
        order.setEstimatedDays(dto.getEstimatedDays());
        order.setPlanRemark(dto.getPlanRemark());
        // 申报运输里程：由处置企业填写。系统算的 estimatedDistance 要到「运输路线」页
        // 调路线接口时才写回，且同城会算成 0，所以这里的申报值才是页面上主展示的里程。
        order.setDeclaredDistance(dto.getDeclaredDistance());
        order.setStatus(OrderStatusEnum.PENDING.getCode());
        orderMapper.insert(order);

        log.info("处置方案已提交，订单编号: {}", order.getOrderNo());
        return convertToVO(order);
    }

    /**
     * 查询处置企业的订单列表（分页）
     * <p>
     * 先通过userId查询处置企业ID，再按企业ID查询订单。
     * 支持按订单状态筛选，按创建时间倒序排列。
     * <p>
     * 注意：形参名虽是 disposerId，语义其实是<b>用户ID</b>；若该用户尚未完善处置企业信息，
     * 本方法返回空分页结果而不是抛异常，前端会表现为「暂无订单」。
     *
     * @param disposerId 处置企业用户ID
     * @param status     订单状态筛选（可选）
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果，订单VO含固废名称、处置企业名称
     */
    @Override
    public PageResult<DisposalOrderVO> queryOrders(Long disposerId, Integer status, Integer page, Integer size) {
        DisposerEnterprise disposer = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        if (disposer == null) {
            return PageResult.of(0, page, size, List.of());
        }

        LambdaQueryWrapper<DisposalOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DisposalOrder::getDisposerId, disposer.getId());
        if (status != null) {
            wrapper.eq(DisposalOrder::getStatus, status);
        }
        wrapper.orderByDesc(DisposalOrder::getCreateTime);

        Page<DisposalOrder> pageParam = new Page<>(page, size);
        Page<DisposalOrder> resultPage = orderMapper.selectPage(pageParam, wrapper);

        List<DisposalOrderVO> voList = resultPage.getRecords().stream()
                .map(this::convertToVO)
                .collect(Collectors.toList());

        return PageResult.of(resultPage.getTotal(), page, size, voList);
    }

    /**
     * 查询产生企业的订单列表（分页）
     * <p>
     * 产生企业查看所有处置企业提交的处置方案。
     *
     * @param producerId 产生企业ID
     * @param status     订单状态筛选（可选）
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果
     */
    @Override
    public PageResult<DisposalOrderVO> queryProducerOrders(Long producerId, Integer status, Integer page, Integer size) {
        LambdaQueryWrapper<DisposalOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DisposalOrder::getProducerId, producerId);
        if (status != null) {
            wrapper.eq(DisposalOrder::getStatus, status);
        }
        wrapper.orderByDesc(DisposalOrder::getCreateTime);

        Page<DisposalOrder> pageParam = new Page<>(page, size);
        Page<DisposalOrder> resultPage = orderMapper.selectPage(pageParam, wrapper);

        List<DisposalOrderVO> voList = resultPage.getRecords().stream()
                .map(this::convertToVO)
                .collect(Collectors.toList());

        return PageResult.of(resultPage.getTotal(), page, size, voList);
    }

    /**
     * 查看订单详情
     * <p>
     * 查询订单并填充关联的固废名称、双方企业名称和状态描述。
     *
     * <p>
     * 注意：归属校验由 {@link #isOrderParticipant} 完成，产废方与处置方都放行；
     * 它比对的是订单表中的<b>企业ID</b>，所以必须先把 userId 换算成企业ID，
     * 直接拿 userId 与订单字段比较会永远不相等（这也是最容易被误判为「没数据」的地方）。
     *
     * @param orderId 订单ID
     * @param currentUserId 当前登录用户ID（来自 JWT），为 null 时一律判为无权限
     * @return 订单详情VO
     * @throws BusinessException 如果订单不存在
     * @throws BusinessException 如果当前用户既非产废方也非处置方（403）
     */
    @Override
    public DisposalOrderVO getOrderDetail(Long orderId, Long currentUserId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        // 归属校验：只有该订单的产废方或处置方本人可以查看
        if (!isOrderParticipant(order, currentUserId)) {
            throw new BusinessException(403, "无权查看此订单");
        }
        return convertToVO(order);
    }

    /**
     * 判断当前登录用户是否为订单参与方（产废方企业或处置方企业）
     * <p>
     * 订单表两侧存的都是<b>企业ID</b>，而 JWT 中只有 userId，需要先转换再比对。
     *
     * @param order         订单实体
     * @param currentUserId 当前登录用户ID
     * @return true-是该订单的参与方
     */
    private boolean isOrderParticipant(DisposalOrder order, Long currentUserId) {
        if (currentUserId == null) {
            return false;
        }
        ProducerEnterprise producer = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, currentUserId));
        if (producer != null && producer.getId().equals(order.getProducerId())) {
            return true;
        }
        DisposerEnterprise disposer = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, currentUserId));
        return disposer != null && disposer.getId().equals(order.getDisposerId());
    }

    /**
     * 校验订单状态迁移是否合法，非法时抛 409
     * <p>
     * <b>为什么需要它</b>：修复前 {@link #updateProgress} 与 {@link #completeOrder}
     * 都<b>只校验归属、不校验状态机</b>，处置企业可以跳过「运输中/处置中」直接把订单
     * 标记为已完成，也可以把已完成订单回退到任意状态；产废企业甚至能把<b>已取消</b>
     * 的订单置为已完成。脏状态会直接污染统计与结算口径。
     * <p>
     * 迁移规则集中在 {@link OrderStatusEnum#canTransitionTo}，本方法只负责
     * 把「非法」翻译成明确的错误提示 —— 提示里带上当前状态与允许的目标状态，
     * 前端据此可直接高亮正确操作，而不是只显示一句「操作失败」。
     * <p>
     * <b>注意</b>：状态码非法（不在 1~6 范围内）与迁移非法是两类错误，
     * 前者属于「参数错误」（400），后者属于「与当前资源状态冲突」（409）。
     *
     * @param order      订单实体，不可为 null
     * @param targetCode 目标状态码
     * @throws BusinessException 状态码非法（400）或迁移非法（409）
     */
    private void assertTransitionAllowed(DisposalOrder order, Integer targetCode) {
        OrderStatusEnum current = OrderStatusEnum.fromCode(order.getStatus()).orElse(null);
        OrderStatusEnum target = OrderStatusEnum.fromCode(targetCode).orElse(null);

        if (target == null) {
            // 目标状态码本身就不存在：属于客户端参数错误
            throw new BusinessException(400, "订单状态不合法");
        }
        if (current == null) {
            // 库里存了历史脏状态（不在枚举内）：不能放行，否则会继续写出更脏的数据
            throw new BusinessException(409, "订单当前状态异常，请联系管理员");
        }
        if (!current.canTransitionTo(target)) {
            throw new BusinessException(409, String.format(
                    "订单当前为「%s」，不能变更为「%s」",
                    current.getDesc(), target.getDesc()));
        }
    }

    /**
     * 更新处置进度
     * <p>
     * 处置企业更新订单状态，流程：已确认→运输中→处置中→已完成。
     * 验证操作权限（订单必须属于当前处置企业）<b>与状态迁移合法性</b>。
     * 当状态更新为「已完成」时自动将关联固废状态更新为「已处置」。
     * <p>
     * <b>状态机校验（本次新增）</b>：此前本方法<b>只校验归属</b>，传任意状态码
     * （跳过中间状态、状态回退、甚至不存在的状态码）都会被直接落库，
     * 约定由前端按 2→3→4→5 的顺序提交、服务端不做兜底 —— 等于没有约束。
     * 现由 {@link #assertTransitionAllowed} 统一把关：只允许
     * CONFIRMED→SHIPPING→DISPOSING→COMPLETED 逐级前进，
     * 跳级与回退一律返回 409。
     * <p>
     * <b>注意</b>：状态为「已完成(5)」时还会写 completeTime 并联动固废表，属于本方法的副作用，
     * 两处更新在同一个事务内，任一失败一起回滚。
     * <p>
     * <b>注意</b>：本方法<b>不能</b>用于取消订单 —— CANCELLED 只能由 {@link #cancelOrder}
     * 在 PENDING 阶段发起（迁移表里 PENDING→CANCELLED 是允许的，但取消有独立的归属规则：
     * 只允许处置方发起）。若处置方在此传 6，会被状态机按当前状态判定。
     *
     * @param orderId 订单ID
     * @param status  新状态码
     * @param userId  操作人用户ID
     * @throws BusinessException 订单不存在、无权限操作、状态码非法（400）或迁移非法（409）
     */
    @Override
    @Transactional
    public void updateProgress(Long orderId, Integer status, Long userId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        // 验证订单属于当前处置企业
        DisposerEnterprise disposer = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, userId));
        if (disposer == null || !disposer.getId().equals(order.getDisposerId())) {
            throw new BusinessException("无权操作此订单");
        }
        // ★ 状态机校验：跳级、回退、非法状态码一律拒绝
        assertTransitionAllowed(order, status);

        order.setStatus(status);
        if (status == OrderStatusEnum.COMPLETED.getCode()) {
            order.setCompleteTime(LocalDateTime.now());
            // 更新固废状态为已处置
            WasteInfo wasteInfo = wasteInfoMapper.selectById(order.getWasteId());
            if (wasteInfo != null) {
                // 3 = 已处置，对应 WasteStatusEnum.COMPLETED
                wasteInfo.setStatus(3);
                wasteInfoMapper.updateById(wasteInfo);
            }
        }
        orderMapper.updateById(order);
    }

    /**
     * 产生企业确认处置方案
     * <p>
     * 校验产生企业身份和订单状态（必须为「待确认」），确认后状态变为「已确认」。
     * <p>
     * 注意：{@code producerId} 是<b>产生企业ID</b>（不是用户ID），由 Controller 从 JWT 解析后传入。
     * <p>
     * 注意：「订单不存在」与「订单不属于当前企业」被合并为同一条提示，
     * 避免通过报错差异探测他人订单是否存在（订单ID枚举）。
     * <p>
     * 注意：确认后订单进入「已确认(2)」，从此不可再取消 —— 取消只在「待确认」状态开放。
     *
     * @param orderId    订单ID
     * @param producerId 产生企业ID（权限校验）
     * @throws BusinessException 如果无权限或状态不正确
     */
    @Override
    @Transactional
    public void confirmOrder(Long orderId, Long producerId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null || !order.getProducerId().equals(producerId)) {
            throw new BusinessException("无权操作此订单");
        }
        if (order.getStatus() != OrderStatusEnum.PENDING.getCode()) {
            throw new BusinessException("订单状态不正确，无法确认");
        }
        order.setStatus(OrderStatusEnum.CONFIRMED.getCode());
        orderMapper.updateById(order);
    }

    /**
     * 评分允许的最小值
     */
    private static final int RATING_MIN = 1;

    /**
     * 评分允许的最大值
     */
    private static final int RATING_MAX = 5;

    /**
     * 产生企业确认处置完成并评价
     * <p>
     * 将订单状态设为「已完成」，记录完成时间、评分和评价。
     * 同时更新关联固废状态为「已处置」。
     * <p>
     * 注意：{@code producerId} 是<b>产生企业ID</b>（不是用户ID），由 Controller 从 JWT 解析后传入。
     * <p>
     * <b>状态机校验（本次新增）</b>：此前本方法<b>只校验归属、不校验当前状态</b> ——
     * 处于任意状态（<b>含已取消</b>）的订单都能被直接置为「已完成」，
     * 等于产废方可以把一笔已取消的交易「复活」成完成，处置量与评价数据随之被凭空造出来。
     * 现由 {@link #assertTransitionAllowed} 统一把关：只有「处置中」可以迁移到「已完成」，
     * 即处置方必须先把进度推进到「处置中」，产废方才能确认完成。
     * <p>
     * <b>评分范围校验（本次新增）</b>：此前 {@code rating} 原样落库，
     * 传 0、负数、99 都会被写入，而统计接口会对它求平均（{@code avgRating}）——
     * 一个越界值就能把整家企业的评分拉成离谱的数字。现限定为 1~5。
     *
     * @param orderId    订单ID
     * @param producerId 产生企业ID（权限校验）
     * @param rating     评分（可选），1-5 星；传 null 表示不评分
     * @param remark     评价备注（可选）
     * @throws BusinessException 无权限（403）、状态不允许完成（409）、评分越界（400）
     */
    @Override
    @Transactional
    public void completeOrder(Long orderId, Long producerId, Integer rating, String remark) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null || !order.getProducerId().equals(producerId)) {
            throw new BusinessException("无权操作此订单");
        }
        // ★ 评分范围校验放在写库之前：越界值一旦落库就会污染 avgRating 统计
        if (rating != null && (rating < RATING_MIN || rating > RATING_MAX)) {
            throw new BusinessException(400,
                    String.format("评分需在 %d 到 %d 之间", RATING_MIN, RATING_MAX));
        }
        // ★ 状态机校验：只有「处置中」可以迁移到「已完成」
        assertTransitionAllowed(order, OrderStatusEnum.COMPLETED.getCode());

        order.setStatus(OrderStatusEnum.COMPLETED.getCode());
        order.setCompleteTime(LocalDateTime.now());
        order.setRating(rating);
        order.setRemark(remark);
        orderMapper.updateById(order);

        // 更新固废状态
        // 与 updateProgress 在「已完成」时的联动保持一致：处置完成后固废不再回到市场
        WasteInfo wasteInfo = wasteInfoMapper.selectById(order.getWasteId());
        if (wasteInfo != null) {
            // 3 = 已处置，对应 WasteStatusEnum.COMPLETED
            wasteInfo.setStatus(3);
            wasteInfoMapper.updateById(wasteInfo);
        }
    }

    /**
     * 取消订单
     * <p>
     * 仅「待确认」状态的订单可以取消。取消后恢复关联固废状态为「待处置」。
     * <p>
     * 注意：本方法只校验<b>处置方</b>归属，产废方调用会被判为无权操作；
     * 校验顺序是「先归属、后状态」，因此操作他人订单统一返回 403，不会泄露该订单的当前状态。
     *
     * @param orderId 订单ID
     * @param userId  操作人用户ID（权限校验）
     * @throws BusinessException 如果订单不存在或状态不可取消
     * @throws BusinessException 如果当前用户不是该订单的处置方（403）
     */
    @Override
    @Transactional
    public void cancelOrder(Long orderId, Long userId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        // 归属校验：只有订单所属的处置企业可以取消（原实现未做任何校验，任何登录用户都能取消他人订单）
        DisposerEnterprise disposer = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, userId));
        if (disposer == null || !disposer.getId().equals(order.getDisposerId())) {
            throw new BusinessException(403, "无权操作此订单");
        }
        // 只有待确认状态的订单可以取消 —— 规则与迁移表保持同一来源，避免两处判断漂移
        assertTransitionAllowed(order, OrderStatusEnum.CANCELLED.getCode());
        order.setStatus(OrderStatusEnum.CANCELLED.getCode());
        orderMapper.updateById(order);

        // 恢复固废状态为待处置
        // 让固废重新回到市场供其他处置企业接单 —— 这也是接单必须先原子抢占的原因：
        // 抢占一旦成功，固废就被置为「处置中」，只有在这里显式恢复才不会被永久锁死
        WasteInfo wasteInfo = wasteInfoMapper.selectById(order.getWasteId());
        if (wasteInfo != null) {
            // 1 = 待处置，对应 WasteStatusEnum.PUBLISHED
            wasteInfo.setStatus(1);
            wasteInfoMapper.updateById(wasteInfo);
        }
    }

    /**
     * 将订单实体转换为VO（填充关联信息）
     * <p>
     * 填充固废名称、产生企业名称、处置企业名称和订单状态描述。
     *
     * @param order 订单实体
     * @return 包含完整关联信息的订单VO
     */
    private DisposalOrderVO convertToVO(DisposalOrder order) {
        DisposalOrderVO vo = new DisposalOrderVO();
        BeanUtil.copyProperties(order, vo);

        // 填充固废名称
        WasteInfo waste = wasteInfoMapper.selectById(order.getWasteId());
        if (waste != null) {
            vo.setWasteName(waste.getWasteName());
        }

        // 填充企业名称
        ProducerEnterprise producer = producerMapper.selectById(order.getProducerId());
        if (producer != null) {
            vo.setProducerName(producer.getEnterpriseName());
        }
        DisposerEnterprise disposer = disposerMapper.selectById(order.getDisposerId());
        if (disposer != null) {
            vo.setDisposerName(disposer.getEnterpriseName());
        }

        // 填充状态描述
        for (OrderStatusEnum statusEnum : OrderStatusEnum.values()) {
            if (statusEnum.getCode() == order.getStatus()) {
                vo.setStatusDesc(statusEnum.getDesc());
                break;
            }
        }

        return vo;
    }
}
