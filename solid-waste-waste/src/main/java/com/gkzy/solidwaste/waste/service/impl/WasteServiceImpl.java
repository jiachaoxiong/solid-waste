package com.gkzy.solidwaste.waste.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gkzy.solidwaste.common.BusinessException;
import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.gkzy.solidwaste.waste.dto.WasteDetailVO;
import com.gkzy.solidwaste.waste.dto.WastePublishDTO;
import com.gkzy.solidwaste.waste.dto.WasteQueryDTO;
import com.gkzy.solidwaste.waste.entity.WasteCategory;
import com.gkzy.solidwaste.waste.entity.WasteInfo;
import com.gkzy.solidwaste.waste.mapper.WasteCategoryMapper;
import com.gkzy.solidwaste.waste.mapper.WasteInfoMapper;
import com.gkzy.solidwaste.waste.service.WasteService;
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

    @Override
    @Transactional
    public void update(Long wasteId, WastePublishDTO dto) {
        WasteInfo wasteInfo = wasteInfoMapper.selectById(wasteId);
        if (wasteInfo == null) {
            throw new BusinessException("固废信息不存在");
        }
        BeanUtil.copyProperties(dto, wasteInfo, "id", "producerId", "createTime", "status", "publishTime");
        wasteInfoMapper.updateById(wasteInfo);
    }

    @Override
    @Transactional
    public void offline(Long wasteId) {
        WasteInfo wasteInfo = wasteInfoMapper.selectById(wasteId);
        if (wasteInfo == null) {
            throw new BusinessException("固废信息不存在");
        }
        wasteInfo.setStatus(0);
        wasteInfoMapper.updateById(wasteInfo);
    }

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

    @Override
    public WasteDetailVO getDetail(Long wasteId) {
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
        // 填充企业名称和所在城市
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

    @Override
    public PageResult<WasteInfo> queryByProducer(Long producerId, Integer page, Integer size) {
        Page<WasteInfo> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<WasteInfo> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WasteInfo::getProducerId, producerId)
               .ne(WasteInfo::getStatus, 0)  // 排除已下架
               .orderByDesc(WasteInfo::getPublishTime);
        Page<WasteInfo> resultPage = wasteInfoMapper.selectPage(pageParam, wrapper);
        return PageResult.of(resultPage.getTotal(), page, size, resultPage.getRecords());
    }
}
