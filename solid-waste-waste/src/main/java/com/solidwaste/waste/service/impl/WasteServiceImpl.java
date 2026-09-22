package com.solidwaste.waste.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.PageResult;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 固废信息服务实现
 * ★ 通过索引优化和SQL重构解决复杂关联查询性能问题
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
     *
     * @param wasteInfo      固废实体
     * @param producerUserId 当前登录用户ID（来自 JWT）
     * @throws BusinessException 无权操作时抛出 403
     */
    private void assertWasteOwner(WasteInfo wasteInfo, Long producerUserId) {
        ProducerEnterprise enterprise = producerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, producerUserId));
        if (enterprise == null || !enterprise.getId().equals(wasteInfo.getProducerId())) {
            throw new BusinessException(403, "无权操作此固废信息");
        }
    }

    /**
     * 发布固废信息
     * <p>
     * 将DTO属性复制到实体，设置生产者ID、初始状态为「待处置」（status=1），
     * 记录发布时间后插入数据库。使用事务保证数据一致性。
     *
     * @param producerId 产生企业ID
     * @param dto        固废发布请求
     */
    @Override
    @Transactional
    public void publish(Long producerId, WastePublishDTO dto) {
        WasteInfo wasteInfo = new WasteInfo();
        BeanUtil.copyProperties(dto, wasteInfo);
        wasteInfo.setProducerId(producerId);
        wasteInfo.setStatus(1); // 待处置
        wasteInfo.setPublishTime(LocalDateTime.now());
        wasteInfoMapper.insert(wasteInfo);
    }

    /**
     * 修改固废信息
     * <p>
     * 先校验固废是否存在，再将DTO属性复制到实体（忽略id、producerId、createTime、status、publishTime等不可修改字段），
     * 最后更新数据库。
     *
     * @param wasteId 固废信息ID
     * @param dto     修改后的固废信息
     * @throws BusinessException 如果固废信息不存在
     */
    @Override
    @Transactional
    public void update(Long wasteId, Long producerUserId, WastePublishDTO dto) {
        WasteInfo wasteInfo = wasteInfoMapper.selectById(wasteId);
        if (wasteInfo == null) {
            throw new BusinessException("固废信息不存在");
        }
        // 归属校验：只能修改本企业发布的固废
        assertWasteOwner(wasteInfo, producerUserId);
        // 忽略不可修改字段：id、producerId、createTime、status、publishTime
        BeanUtil.copyProperties(dto, wasteInfo, "id", "producerId", "createTime", "status", "publishTime");
        wasteInfoMapper.updateById(wasteInfo);
    }

    /**
     * 下架固废信息
     * <p>
     * 将固废状态设为「已下架」（status=0），下架后不再在公开市场展示。
     *
     * @param wasteId 固废信息ID
     * @throws BusinessException 如果固废信息不存在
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
     *
     * @param query 查询条件，包含分页参数和多维筛选条件
     * @return 分页结果，WasteDetailVO包含固废详情及关联的企业和分类信息
     */
    @Override
    public PageResult<WasteDetailVO> queryList(WasteQueryDTO query) {
        // 构建查询条件（按索引顺序编写WHERE，使用覆盖索引避免回表）
        LambdaQueryWrapper<WasteInfo> wrapper = new LambdaQueryWrapper<>();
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
        if (query.getHazardLevel() != null) {
            wrapper.eq(WasteInfo::getHazardLevel, query.getHazardLevel());
        }
        // 按发布时间倒序（idx_publish_time索引）
        wrapper.orderByDesc(WasteInfo::getPublishTime);

        Page<WasteInfo> page = new Page<>(query.getPage(), query.getSize());
        Page<WasteInfo> resultPage = wasteInfoMapper.selectPage(page, wrapper);

        // 转换为VO（含分类名称、企业名称、所在城市）
        List<WasteDetailVO> voList = resultPage.getRecords().stream().map(waste -> {
            WasteDetailVO vo = new WasteDetailVO();
            BeanUtil.copyProperties(waste, vo);
            // 填充分类名称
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
        WasteDetailVO vo = new WasteDetailVO();
        BeanUtil.copyProperties(wasteInfo, vo);
        // 填充分类名称
        WasteCategory category = categoryMapper.selectById(wasteInfo.getCategoryId());
        if (category != null) {
            vo.setCategoryName(category.getCategoryName());
        }
        // 填充企业名称、地址、城市、联系电话等企业信息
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
     *
     * @param producerId 产生企业ID
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果
     */
    @Override
    public PageResult<WasteInfo> queryByProducer(Long producerId, Integer page, Integer size) {
        Page<WasteInfo> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<WasteInfo> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WasteInfo::getProducerId, producerId)
               .ne(WasteInfo::getStatus, 0)  // 排除已下架的固废（status=0）
               .orderByDesc(WasteInfo::getPublishTime);
        Page<WasteInfo> resultPage = wasteInfoMapper.selectPage(pageParam, wrapper);
        return PageResult.of(resultPage.getTotal(), page, size, resultPage.getRecords());
    }
}
