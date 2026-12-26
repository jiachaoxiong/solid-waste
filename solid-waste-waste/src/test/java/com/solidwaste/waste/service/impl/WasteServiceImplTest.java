package com.solidwaste.waste.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.enums.AuditStatusEnum;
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
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * WasteServiceImpl 单元测试
 * <p>
 * 测试固废信息服务实现类的核心业务逻辑，包括固废的发布、修改、下架和查询。
 * 使用 Mockito 模拟 Mapper 层依赖，验证方法调用、参数传递和异常处理。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("固废信息服务实现 - 单元测试")
class WasteServiceImplTest {

    @Mock
    private WasteInfoMapper wasteInfoMapper;

    @Mock
    private WasteCategoryMapper categoryMapper;

    @Mock
    private ProducerEnterpriseMapper producerEnterpriseMapper;

    @InjectMocks
    private WasteServiceImpl wasteService;

    /** 测试用的「当前登录用户ID」（产生企业用户） */
    private static final Long PRODUCER_USER_ID = 3L;

    /**
     * 构造产生企业实体（仅设置归属校验所需字段）
     * <p>
     * <b>默认已通过审核</b>：发布固废要求企业 {@code auditStatus = 1}，
     * 若不设置该字段，{@code AuditStatusEnum.isApproved(null)} 会判为未通过并抛 403。
     * 需要「未审核」场景的用例请显式覆盖该字段。
     */
    private static ProducerEnterprise buildProducerEnterprise(Long enterpriseId, Long userId) {
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(enterpriseId);
        enterprise.setUserId(userId);
        enterprise.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
        return enterprise;
    }

    /**
     * 构造「已通过审核」的产生企业 —— 供发布用例 stub {@code selectById} 使用
     * <p>
     * 发布流程会按 producerId 查企业以校验审核状态，因此每个发布用例都必须 stub 它。
     *
     * @param enterpriseId 企业ID
     * @return 审核通过的产生企业
     */
    private static ProducerEnterprise approvedProducer(Long enterpriseId) {
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(enterpriseId);
        enterprise.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
        return enterprise;
    }

    /**
     * 预热 MyBatis-Plus 的实体元信息（TableInfo / lambda 缓存）。
     * <p>
     * MyBatis-Plus 3.5.9 起，嵌套 lambda 条件（如 queryList 中的
     * {@code and(w -> w.in(WasteInfo::getCategoryId, ...))}）要求该实体已注册 TableInfo，
     * 否则 {@code AbstractLambdaWrapper} 会抛出
     * {@code MybatisPlusException: can not find lambda cache for this entity}。
     * 纯 Mockito 单测不经过 MyBatis 启动流程，故在此手动初始化。
     */
    @BeforeAll
    static void initMybatisPlusTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WasteInfo.class);
        TableInfoHelper.initTableInfo(assistant, WasteCategory.class);
    }

    // ==================== 发布固废测试 ====================

    @Nested
    @DisplayName("发布固废信息 - publish")
    class PublishTests {

        @Test
        @DisplayName("应该成功发布固废信息并设置初始状态为待处置")
        void shouldPublishWasteSuccessfully() {
            // Given：准备发布数据
            Long producerId = 1L;
            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("建筑渣土");
            dto.setQuantity(new BigDecimal("50.5"));
            dto.setUnit("吨");
            dto.setStorageAddress("北京市朝阳区某工地");
            dto.setHazardLevel(1);

            when(producerEnterpriseMapper.selectById(producerId)).thenReturn(approvedProducer(producerId));
            when(wasteInfoMapper.insert(any(WasteInfo.class))).thenReturn(1);

            // When：执行发布操作
            wasteService.publish(producerId, dto);

            // Then：验证 insert 被调用，且参数正确
            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).insert(captor.capture());
            WasteInfo saved = captor.getValue();

            assertThat(saved.getProducerId()).isEqualTo(producerId);
            assertThat(saved.getWasteName()).isEqualTo("建筑渣土");
            assertThat(saved.getQuantity()).isEqualTo(new BigDecimal("50.5"));
            assertThat(saved.getStatus()).isEqualTo(1); // 待处置
            assertThat(saved.getPublishTime()).isNotNull();
        }

        @Test
        @DisplayName("发布时应该正确设置发布时间的当前时间戳")
        void shouldSetPublishTimeWhenPublishing() {
            // Given
            Long producerId = 2L;
            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("废金属");
            dto.setQuantity(BigDecimal.ONE);
            dto.setStorageAddress("天津滨海新区");

            when(producerEnterpriseMapper.selectById(producerId)).thenReturn(approvedProducer(producerId));
            when(wasteInfoMapper.insert(any(WasteInfo.class))).thenReturn(1);

            // When
            wasteService.publish(producerId, dto);

            // Then：发布时间应接近当前时间
            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).insert(captor.capture());
            assertThat(captor.getValue().getPublishTime())
                    .isBeforeOrEqualTo(LocalDateTime.now());
        }

        /**
         * 以下用例锁住「未通过入驻审核的企业不得发布固废」。
         * <p>
         * 修复前 {@code auditStatus} 在业务链路中完全未被读取 ——
         * 任何刚注册（待审核）甚至已被驳回的企业都能直接往市场投放固废，
         * 「企业入驻审核」这一环在业务上等于不存在。
         * <p>
         * 反事实：去掉 {@code assertProducerApproved} 调用 → 这三个用例全部失败。
         */
        @ParameterizedTest
        @NullSource
        @ValueSource(ints = {0, 2, 99})
        @DisplayName("未通过审核（待审/驳回/脏值/null）的企业发布固废应被拒绝（403）")
        void shouldRejectPublishWhenProducerNotApproved(Integer auditStatus) {
            Long producerId = 1L;
            ProducerEnterprise enterprise = new ProducerEnterprise();
            enterprise.setId(producerId);
            enterprise.setAuditStatus(auditStatus);
            when(producerEnterpriseMapper.selectById(producerId)).thenReturn(enterprise);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("建筑渣土");
            dto.setQuantity(BigDecimal.ONE);

            assertThatThrownBy(() -> wasteService.publish(producerId, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("尚未通过入驻审核")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);

            // 关键：被拒绝时绝不能写库
            verify(wasteInfoMapper, never()).insert(any(WasteInfo.class));
        }

        @Test
        @DisplayName("企业记录不存在时同样拒绝发布（不得 NPE，也不得写库）")
        void shouldRejectPublishWhenProducerMissing() {
            Long producerId = 1L;
            when(producerEnterpriseMapper.selectById(producerId)).thenReturn(null);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("建筑渣土");
            dto.setQuantity(BigDecimal.ONE);

            assertThatThrownBy(() -> wasteService.publish(producerId, dto))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);

            verify(wasteInfoMapper, never()).insert(any(WasteInfo.class));
        }
    }

    // ==================== 坐标推导测试 ====================
    // 背景：前端发布固废的表单里没有经纬度输入框，坐标恒为 NULL，
    // 而运输路线必须有坐标才能算距离（缺坐标时后端会抛"缺少经纬度坐标"）。
    // 口径取自种子数据：固废坐标≈其产生企业的坐标。

    @Nested
    @DisplayName("发布/修改固废时补齐坐标")
    class CoordinateDefaults {

        /** 构造一个只有城市、没有坐标的产生企业（老数据的样子）—— 已通过审核，否则发布会被 403 拦下 */
        private ProducerEnterprise producerWithCity(String city) {
            ProducerEnterprise producer = new ProducerEnterprise();
            producer.setId(1L);
            producer.setCity(city);
            producer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            return producer;
        }

        @Test
        @DisplayName("发布：产生企业有坐标 → 固废继承该坐标（与种子数据同口径）")
        void shouldInheritProducerCoordinatesOnPublish() {
            ProducerEnterprise producer = producerWithCity("北京市");
            producer.setLongitude(new BigDecimal("116.2157000"));
            producer.setLatitude(new BigDecimal("39.9100000"));
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(producer);
            when(wasteInfoMapper.insert(any(WasteInfo.class))).thenReturn(1);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("转炉钢渣");
            dto.setQuantity(BigDecimal.ONE);
            dto.setStorageAddress("北京市石景山区");

            wasteService.publish(1L, dto);

            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).insert(captor.capture());
            WasteInfo saved = captor.getValue();

            assertThat(saved.getLongitude()).isEqualByComparingTo("116.2157000");
            assertThat(saved.getLatitude()).isEqualByComparingTo("39.9100000");
        }

        @Test
        @DisplayName("发布：产生企业也只有城市（老数据）→ 退到城市中心点")
        void shouldFallbackToCityCentroidOnPublish() {
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(producerWithCity("唐山市"));
            when(wasteInfoMapper.insert(any(WasteInfo.class))).thenReturn(1);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("铜冶炼渣");
            dto.setQuantity(BigDecimal.ONE);

            wasteService.publish(1L, dto);
            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).insert(captor.capture());
            assertThat(captor.getValue().getLongitude()).isEqualByComparingTo("118.1802");
            assertThat(captor.getValue().getLatitude()).isEqualByComparingTo("39.6309");
        }

        @Test
        @DisplayName("发布：调用方显式传入坐标时以传入值为准")
        void shouldPreferExplicitCoordinatesOnPublish() {
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(approvedProducer(1L));
            when(wasteInfoMapper.insert(any(WasteInfo.class))).thenReturn(1);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("自定义坐标的固废");
            dto.setQuantity(BigDecimal.ONE);
            dto.setLongitude(new BigDecimal("115.0000"));
            dto.setLatitude(new BigDecimal("37.0000"));

            wasteService.publish(1L, dto);

            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).insert(captor.capture());
            assertThat(captor.getValue().getLongitude()).isEqualByComparingTo("115.0000");
            assertThat(captor.getValue().getLatitude()).isEqualByComparingTo("37.0000");
            // 注：原断言「显式给了坐标就不该再去查企业」已失效 ——
            // 发布流程现在必须查企业以校验入驻审核状态（assertProducerApproved），
            // 该查询与坐标推导无关，坐标仍以显式传入值为准。
        }

        @Test
        @DisplayName("修改：库中原有坐标不能被覆盖（表单不提交经纬度）")
        void shouldKeepExistingCoordinatesOnUpdate() {
            WasteInfo existing = new WasteInfo();
            existing.setId(5L);
            existing.setProducerId(1L);
            existing.setLongitude(new BigDecimal("116.2180000"));
            existing.setLatitude(new BigDecimal("39.9120000"));
            when(wasteInfoMapper.selectById(5L)).thenReturn(existing);

            // 归属校验走 selectOne（按 userId）；本用例固废原本就有坐标，
            // 因此**不会**再去查产生企业 —— 多余的 stub 会被 Mockito 判为 UnnecessaryStubbing
            ProducerEnterprise producer = buildProducerEnterprise(1L, PRODUCER_USER_ID);
            producer.setCity("北京市");
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(producer);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("废镁碳砖（改名）");
            dto.setQuantity(new BigDecimal("3"));
            // 不传经纬度

            wasteService.update(5L, PRODUCER_USER_ID, dto);

            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(captor.capture());
            WasteInfo updated = captor.getValue();

            // 原坐标必须原样保留 —— 若被 copyProperties 冲成 null 再按城市推导，
            // 精确厂址就降级成城市中心点，同城运输距离会直接变成 0 公里
            assertThat(updated.getLongitude()).isEqualByComparingTo("116.2180000");
            assertThat(updated.getLatitude()).isEqualByComparingTo("39.9120000");
        }

        @Test
        @DisplayName("修改：原本就没有坐标的老数据，重存一次即可补上（用户无需重新发布）")
        void shouldBackfillCoordinatesOnUpdateForLegacyRow() {
            WasteInfo existing = new WasteInfo();
            existing.setId(22L);
            existing.setProducerId(1L);
            // longitude / latitude 保持 null —— 老数据
            when(wasteInfoMapper.selectById(22L)).thenReturn(existing);

            ProducerEnterprise producer = buildProducerEnterprise(1L, PRODUCER_USER_ID);
            producer.setCity("北京市");
            producer.setLongitude(new BigDecimal("116.1400000"));
            producer.setLatitude(new BigDecimal("39.7300000"));
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(producer);
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(producer);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setCategoryId(10L);
            dto.setWasteName("钢渣");
            dto.setQuantity(BigDecimal.ONE);

            wasteService.update(22L, PRODUCER_USER_ID, dto);

            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(captor.capture());
            assertThat(captor.getValue().getLongitude()).isEqualByComparingTo("116.1400000");
        }
    }

    // ==================== 修改固废测试 ====================

    @Nested
    @DisplayName("修改固废信息 - update")
    class UpdateTests {

        @Test
        @DisplayName("应该成功修改已存在的固废信息")
        void shouldUpdateWasteSuccessfully() {
            // Given：模拟数据库中已存在一条固废记录
            Long wasteId = 1L;
            WasteInfo existingWaste = new WasteInfo();
            existingWaste.setId(wasteId);
            existingWaste.setProducerId(1L);
            existingWaste.setWasteName("旧名称");
            existingWaste.setStatus(1);

            when(wasteInfoMapper.selectById(wasteId)).thenReturn(existingWaste);
            when(wasteInfoMapper.updateById(any(WasteInfo.class))).thenReturn(1);
            // 归属校验：当前登录用户绑定的企业ID为1，与固废的 producerId 一致
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildProducerEnterprise(1L, PRODUCER_USER_ID));

            WastePublishDTO dto = new WastePublishDTO();
            dto.setWasteName("新名称");
            dto.setQuantity(new BigDecimal("100"));

            // When
            wasteService.update(wasteId, PRODUCER_USER_ID, dto);

            // Then：验证更新操作被调用
            verify(wasteInfoMapper).updateById(any(WasteInfo.class));
            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(captor.capture());
            assertThat(captor.getValue().getWasteName()).isEqualTo("新名称");
        }

        @Test
        @DisplayName("修改不存在的固废信息时应该抛出BusinessException")
        void shouldThrowExceptionWhenWasteNotFound() {
            // Given：查询返回null表示不存在
            Long wasteId = 999L;
            when(wasteInfoMapper.selectById(wasteId)).thenReturn(null);

            WastePublishDTO dto = new WastePublishDTO();
            dto.setWasteName("不存在");

            // When & Then：应该抛出业务异常
            assertThatThrownBy(() -> wasteService.update(wasteId, PRODUCER_USER_ID, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("固废信息不存在");

            // 验证未执行更新操作
            verify(wasteInfoMapper, never()).updateById(any(WasteInfo.class));
        }

        @Test
        @DisplayName("越权修改：非本企业的固废应被拒绝（403）")
        void shouldRejectUpdateWhenNotOwner() {
            // Given：固废属于企业1，而当前登录用户绑定的是企业2
            Long wasteId = 1L;
            WasteInfo othersWaste = new WasteInfo();
            othersWaste.setId(wasteId);
            othersWaste.setProducerId(1L);

            when(wasteInfoMapper.selectById(wasteId)).thenReturn(othersWaste);
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildProducerEnterprise(2L, PRODUCER_USER_ID));

            WastePublishDTO dto = new WastePublishDTO();
            dto.setWasteName("越权改名");

            // When & Then：必须抛出 403 且不得落库
            assertThatThrownBy(() -> wasteService.update(wasteId, PRODUCER_USER_ID, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权操作此固废信息")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);
            verify(wasteInfoMapper, never()).updateById(any(WasteInfo.class));
        }

        @Test
        @DisplayName("修改时不应覆盖不可修改字段（id、producerId、createTime、status、publishTime）")
        void shouldNotOverrideImmutableFields() {
            // Given
            Long wasteId = 1L;
            LocalDateTime originalTime = LocalDateTime.of(2026, 1, 1, 10, 0);
            WasteInfo existing = new WasteInfo();
            existing.setId(wasteId);
            existing.setProducerId(5L);
            existing.setCreateTime(originalTime);
            existing.setStatus(1);
            existing.setPublishTime(originalTime);

            when(wasteInfoMapper.selectById(wasteId)).thenReturn(existing);
            when(wasteInfoMapper.updateById(any(WasteInfo.class))).thenReturn(1);
            // 归属校验：当前登录用户绑定的企业ID为5，与固废的 producerId 一致
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildProducerEnterprise(5L, PRODUCER_USER_ID));

            WastePublishDTO dto = new WastePublishDTO();
            dto.setWasteName("改名后");

            // When
            wasteService.update(wasteId, PRODUCER_USER_ID, dto);

            // Then：不可变字段保持原值
            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(captor.capture());
            WasteInfo updated = captor.getValue();
            assertThat(updated.getProducerId()).isEqualTo(5L);
            assertThat(updated.getStatus()).isEqualTo(1);
            assertThat(updated.getPublishTime()).isEqualTo(originalTime);
        }
    }

    // ==================== 下架固废测试 ====================

    @Nested
    @DisplayName("下架固废信息 - offline")
    class OfflineTests {

        @Test
        @DisplayName("应该成功下架已存在的固废，状态设为0")
        void shouldOfflineWasteSuccessfully() {
            // Given
            Long wasteId = 1L;
            WasteInfo waste = new WasteInfo();
            waste.setId(wasteId);
            waste.setProducerId(1L);
            waste.setStatus(1); // 当前为待处置

            when(wasteInfoMapper.selectById(wasteId)).thenReturn(waste);
            when(wasteInfoMapper.updateById(any(WasteInfo.class))).thenReturn(1);
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildProducerEnterprise(1L, PRODUCER_USER_ID));

            // When
            wasteService.offline(wasteId, PRODUCER_USER_ID);

            // Then：状态应改为已下架(0)
            ArgumentCaptor<WasteInfo> captor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(0);
        }

        @Test
        @DisplayName("下架不存在的固废时应该抛出BusinessException")
        void shouldThrowExceptionWhenOfflineNonExistentWaste() {
            // Given
            Long wasteId = 999L;
            when(wasteInfoMapper.selectById(wasteId)).thenReturn(null);

            // When & Then
            assertThatThrownBy(() -> wasteService.offline(wasteId, PRODUCER_USER_ID))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("固废信息不存在");

            verify(wasteInfoMapper, never()).updateById(any(WasteInfo.class));
        }

        @Test
        @DisplayName("越权下架：非本企业的固废应被拒绝（403）")
        void shouldRejectOfflineWhenNotOwner() {
            // Given：固废属于企业1，当前登录用户绑定企业2
            Long wasteId = 1L;
            WasteInfo othersWaste = new WasteInfo();
            othersWaste.setId(wasteId);
            othersWaste.setProducerId(1L);
            othersWaste.setStatus(1);

            when(wasteInfoMapper.selectById(wasteId)).thenReturn(othersWaste);
            when(producerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildProducerEnterprise(2L, PRODUCER_USER_ID));

            // When & Then
            assertThatThrownBy(() -> wasteService.offline(wasteId, PRODUCER_USER_ID))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权操作此固废信息");
            verify(wasteInfoMapper, never()).updateById(any(WasteInfo.class));
        }
    }

    // ==================== 查询固废详情测试 ====================

    @Nested
    @DisplayName("查询固废详情 - getDetail")
    class GetDetailTests {

        @Test
        @DisplayName("应该返回固废详情并填充关联的企业和分类信息")
        void shouldReturnDetailWithRelatedInfo() {
            // Given：准备固废、分类、企业数据
            Long wasteId = 1L;
            WasteInfo waste = new WasteInfo();
            waste.setId(wasteId);
            waste.setCategoryId(10L);
            waste.setProducerId(5L);
            waste.setWasteName("测试固废");
            waste.setStatus(1);

            WasteCategory category = new WasteCategory();
            category.setId(10L);
            category.setCategoryName("建筑垃圾");

            ProducerEnterprise enterprise = new ProducerEnterprise();
            enterprise.setId(5L);
            enterprise.setEnterpriseName("北京测试建筑公司");
            enterprise.setCity("北京");
            enterprise.setCreditCode("91110000TEST123456");
            enterprise.setAddress("北京市海淀区");
            enterprise.setContactPhone("010-12345678");

            when(wasteInfoMapper.selectById(wasteId)).thenReturn(waste);
            when(categoryMapper.selectById(10L)).thenReturn(category);
            when(producerEnterpriseMapper.selectById(5L)).thenReturn(enterprise);

            // When
            WasteDetailVO result = wasteService.getDetail(wasteId);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getWasteName()).isEqualTo("测试固废");
            assertThat(result.getCategoryName()).isEqualTo("建筑垃圾");
            assertThat(result.getEnterpriseName()).isEqualTo("北京测试建筑公司");
            assertThat(result.getEnterpriseCity()).isEqualTo("北京");
            assertThat(result.getCreditCode()).isEqualTo("91110000TEST123456");
            assertThat(result.getContactPhone()).isEqualTo("010-12345678");
        }

        @Test
        @DisplayName("查询不存在的固废详情时应该抛出BusinessException")
        void shouldThrowExceptionWhenDetailNotFound() {
            // Given
            Long wasteId = 999L;
            when(wasteInfoMapper.selectById(wasteId)).thenReturn(null);

            // When & Then
            assertThatThrownBy(() -> wasteService.getDetail(wasteId))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("固废信息不存在");
        }
    }

    // ==================== 产生企业查询测试 ====================

    @Nested
    @DisplayName("产生企业查询固废列表 - queryByProducer")
    class QueryByProducerTests {

        @Test
        @DisplayName("应该分页返回产生企业的固废列表")
        void shouldReturnPagedWasteList() {
            // Given
            Long producerId = 1L;
            int page = 1;
            int size = 10;

            WasteInfo waste1 = new WasteInfo();
            waste1.setId(1L);
            waste1.setWasteName("废金属");

            WasteInfo waste2 = new WasteInfo();
            waste2.setId(2L);
            waste2.setWasteName("建筑渣土");

            // 模拟 MyBatis-Plus Page 查询结果
            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(2L);
            when(mockPage.getRecords()).thenReturn(List.of(waste1, waste2));
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            // When
            PageResult<WasteDetailVO> result = wasteService.queryByProducer(producerId, page, size);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getTotal()).isEqualTo(2);
            assertThat(result.getRecords()).hasSize(2);
            assertThat(result.getPage()).isEqualTo(page);
            assertThat(result.getSize()).isEqualTo(size);
        }

        @Test
        @DisplayName("当产生企业没有固废时应该返回空列表")
        void shouldReturnEmptyListWhenNoWaste() {
            // Given
            Long producerId = 99L;

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(0L);
            when(mockPage.getRecords()).thenReturn(List.of());
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            // When
            PageResult<WasteDetailVO> result = wasteService.queryByProducer(producerId, 1, 10);

            // Then
            assertThat(result.getRecords()).isEmpty();
            assertThat(result.getTotal()).isZero();
        }

        /**
         * 测试：返回的是 VO，分类名会被补齐
         * <p>
         * 列表页的「分类」列读的是 {@code categoryName}，而实体只有 {@code categoryId} ——
         * 本方法此前返回实体，导致该列在前端**永远读不到值**。
         */
        @Test
        @DisplayName("返回 VO 并补齐 categoryName（列表页「分类」列依赖它）")
        void shouldEnrichCategoryName() {
            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setWasteName("钢渣");
            waste.setCategoryId(1L);

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(1L);
            when(mockPage.getRecords()).thenReturn(List.of(waste));
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            WasteCategory category = new WasteCategory();
            category.setCategoryName("工业固废");
            when(categoryMapper.selectById(1L)).thenReturn(category);

            // When
            PageResult<WasteDetailVO> result = wasteService.queryByProducer(1L, 1, 10);

            // Then
            assertThat(result.getRecords()).hasSize(1);
            assertThat(result.getRecords().get(0).getWasteName()).isEqualTo("钢渣");
            assertThat(result.getRecords().get(0).getCategoryName()).isEqualTo("工业固废");
        }

        /**
         * 测试：分类被逻辑删除（查不到）时静默留空，不能让整个列表失败
         */
        @Test
        @DisplayName("分类查不到时 categoryName 留空而不是抛异常")
        void shouldLeaveCategoryNameNullWhenCategoryMissing() {
            WasteInfo waste = new WasteInfo();
            waste.setId(2L);
            waste.setCategoryId(999L);

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(1L);
            when(mockPage.getRecords()).thenReturn(List.of(waste));
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);
            when(categoryMapper.selectById(999L)).thenReturn(null);

            PageResult<WasteDetailVO> result = wasteService.queryByProducer(1L, 1, 10);

            assertThat(result.getRecords()).hasSize(1);
            assertThat(result.getRecords().get(0).getCategoryName()).isNull();
        }
    }

    // ==================== 多维筛选查询测试 ====================

    @Nested
    @DisplayName("多维筛选查询 - queryList")
    class QueryListTests {

        @Test
        @DisplayName("按状态筛选查询时应该返回匹配结果")
        void shouldFilterByStatus() {
            // Given
            WasteQueryDTO query = new WasteQueryDTO();
            query.setStatus(1);
            query.setPage(1);
            query.setSize(10);

            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setCategoryId(10L);
            waste.setProducerId(5L);

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(1L);
            when(mockPage.getRecords()).thenReturn(List.of(waste));
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            WasteCategory category = new WasteCategory();
            category.setId(10L);
            category.setCategoryName("建筑垃圾");
            when(categoryMapper.selectById(10L)).thenReturn(category);

            ProducerEnterprise enterprise = new ProducerEnterprise();
            enterprise.setId(5L);
            enterprise.setEnterpriseName("测试企业");
            when(producerEnterpriseMapper.selectById(5L)).thenReturn(enterprise);

            // When
            PageResult<WasteDetailVO> result = wasteService.queryList(query);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getTotal()).isEqualTo(1);
            assertThat(result.getRecords()).hasSize(1);
        }

        @Test
        @DisplayName("按危害等级筛选时应该返回匹配结果")
        void shouldFilterByHazardLevel() {
            // Given
            WasteQueryDTO query = new WasteQueryDTO();
            query.setHazardLevel(3); // 危险固废
            query.setPage(1);
            query.setSize(10);

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(0L);
            when(mockPage.getRecords()).thenReturn(List.of());
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            // When
            PageResult<WasteDetailVO> result = wasteService.queryList(query);

            // Then：没有匹配的危险固废
            assertThat(result.getTotal()).isZero();
            assertThat(result.getRecords()).isEmpty();
        }

        @Test
        @DisplayName("关键词搜索应同时匹配固废名称和企业名称")
        void shouldSearchByKeyword() {
            // Given：搜索"建筑"关键词
            WasteQueryDTO query = new WasteQueryDTO();
            query.setKeyword("建筑");
            query.setPage(1);
            query.setSize(10);

            // 模拟匹配到的企业
            ProducerEnterprise matchedEnterprise = new ProducerEnterprise();
            matchedEnterprise.setId(10L);
            matchedEnterprise.setEnterpriseName("北京建筑公司");
            when(producerEnterpriseMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(matchedEnterprise));

            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setCategoryId(10L);
            waste.setProducerId(10L);

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(1L);
            when(mockPage.getRecords()).thenReturn(List.of(waste));
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            WasteCategory category = new WasteCategory();
            category.setId(10L);
            category.setCategoryName("建筑垃圾");
            when(categoryMapper.selectById(10L)).thenReturn(category);

            ProducerEnterprise enterprise = new ProducerEnterprise();
            enterprise.setId(10L);
            enterprise.setEnterpriseName("北京建筑公司");
            when(producerEnterpriseMapper.selectById(10L)).thenReturn(enterprise);

            // When
            PageResult<WasteDetailVO> result = wasteService.queryList(query);

            // Then
            assertThat(result.getTotal()).isEqualTo(1);
            assertThat(result.getRecords()).hasSize(1);
        }
    }
}
