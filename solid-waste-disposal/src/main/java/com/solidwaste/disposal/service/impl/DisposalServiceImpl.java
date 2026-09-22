package com.solidwaste.disposal.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.PageResult;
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
        order.setProducerId(wasteInfo.getProducerId());
        order.setDisposerId(disposer.getId());
        order.setPlanContent(dto.getPlanContent());
        order.setDisposalMethod(dto.getDisposalMethod());
        order.setTargetProduct(dto.getTargetProduct());
        order.setQuotedPrice(dto.getQuotedPrice());
        order.setAgreedQuantity(dto.getAgreedQuantity());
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
     * @param orderId 订单ID
     * @return 订单详情VO
     * @throws BusinessException 如果订单不存在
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
     * 更新处置进度
     * <p>
     * 处置企业更新订单状态，流程：待确认→已确认→运输中→处置中→已完成。
     * 验证操作权限（订单必须属于当前处置企业）。
     * 当状态更新为「已完成」时自动将关联固废状态更新为「已处置」。
     *
     * @param orderId 订单ID
     * @param status  新状态码
     * @param userId  操作人用户ID
     * @throws BusinessException 如果订单不存在或无权限操作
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
        order.setStatus(status);
        if (status == OrderStatusEnum.COMPLETED.getCode()) {
            order.setCompleteTime(LocalDateTime.now());
            // 更新固废状态为已处置
            WasteInfo wasteInfo = wasteInfoMapper.selectById(order.getWasteId());
            if (wasteInfo != null) {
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
     * 产生企业确认处置完成并评价
     * <p>
     * 将订单状态设为「已完成」，记录完成时间、评分和评价。
     * 同时更新关联固废状态为「已处置」。
     *
     * @param orderId    订单ID
     * @param producerId 产生企业ID（权限校验）
     * @param rating     评分（可选），1-5星
     * @param remark     评价备注（可选）
     * @throws BusinessException 如果无权限操作
     */
    @Override
    @Transactional
    public void completeOrder(Long orderId, Long producerId, Integer rating, String remark) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null || !order.getProducerId().equals(producerId)) {
            throw new BusinessException("无权操作此订单");
        }
        order.setStatus(OrderStatusEnum.COMPLETED.getCode());
        order.setCompleteTime(LocalDateTime.now());
        order.setRating(rating);
        order.setRemark(remark);
        orderMapper.updateById(order);

        // 更新固废状态
        WasteInfo wasteInfo = wasteInfoMapper.selectById(order.getWasteId());
        if (wasteInfo != null) {
            wasteInfo.setStatus(3);
            wasteInfoMapper.updateById(wasteInfo);
        }
    }

    /**
     * 取消订单
     * <p>
     * 仅「待确认」状态的订单可以取消。取消后恢复关联固废状态为「待处置」。
     *
     * @param orderId 订单ID
     * @param userId  操作人用户ID（权限校验）
     * @throws BusinessException 如果订单不存在或状态不可取消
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
        // 只有待确认状态的订单可以取消
        if (order.getStatus() != OrderStatusEnum.PENDING.getCode()) {
            throw new BusinessException("订单当前状态不可取消");
        }
        order.setStatus(OrderStatusEnum.CANCELLED.getCode());
        orderMapper.updateById(order);

        // 恢复固废状态为待处置
        WasteInfo wasteInfo = wasteInfoMapper.selectById(order.getWasteId());
        if (wasteInfo != null) {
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
