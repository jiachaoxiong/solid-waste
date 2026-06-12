package com.gkzy.solidwaste.disposal.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gkzy.solidwaste.common.BusinessException;
import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.common.enums.OrderStatusEnum;
import com.gkzy.solidwaste.common.util.OrderNoGenerator;
import com.gkzy.solidwaste.disposal.dto.DisposalOrderVO;
import com.gkzy.solidwaste.disposal.dto.DisposalPlanDTO;
import com.gkzy.solidwaste.disposal.dto.MarketQueryDTO;
import com.gkzy.solidwaste.disposal.entity.DisposalOrder;
import com.gkzy.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.gkzy.solidwaste.disposal.service.DisposalService;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.gkzy.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.gkzy.solidwaste.waste.dto.WasteDetailVO;
import com.gkzy.solidwaste.waste.entity.WasteCategory;
import com.gkzy.solidwaste.waste.entity.WasteInfo;
import com.gkzy.solidwaste.waste.mapper.WasteCategoryMapper;
import com.gkzy.solidwaste.waste.mapper.WasteInfoMapper;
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

    @Override
    @Transactional
    public DisposalOrderVO submitPlan(Long disposerId, DisposalPlanDTO dto) {
        // 查询固废信息
        WasteInfo wasteInfo = wasteInfoMapper.selectById(dto.getWasteId());
        if (wasteInfo == null || wasteInfo.getStatus() != 1) {
            throw new BusinessException("该固废信息已失效或已被接单");
        }

        // 查询处置企业
        DisposerEnterprise disposer = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        if (disposer == null) {
            throw new BusinessException("请先完善企业信息");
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

        // 将固废状态改为处置中
        wasteInfo.setStatus(2);
        wasteInfoMapper.updateById(wasteInfo);

        log.info("处置方案已提交，订单编号: {}", order.getOrderNo());
        return convertToVO(order);
    }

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

    @Override
    public DisposalOrderVO getOrderDetail(Long orderId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        return convertToVO(order);
    }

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

    @Override
    @Transactional
    public void cancelOrder(Long orderId, Long userId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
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

    /** 将订单实体转换为VO（填充关联信息） */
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
