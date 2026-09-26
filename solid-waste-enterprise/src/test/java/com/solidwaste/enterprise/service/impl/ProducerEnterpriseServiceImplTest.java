package com.solidwaste.enterprise.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ProducerEnterpriseServiceImpl 单元测试
 * <p>
 * 测试产生企业信息管理的核心功能：
 * <ul>
 *   <li>根据用户ID获取企业信息</li>
 *   <li>企业信息的新增与更新（审核状态重置）</li>
 *   <li>根据ID查询企业公开信息</li>
 *   <li>异常场景（企业不存在、信息未完善等）</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProducerEnterpriseServiceImpl 单元测试")
class ProducerEnterpriseServiceImplTest {

    /** 产生企业 Mapper */
    @Mock
    private ProducerEnterpriseMapper producerMapper;

    /** 被测试的产生企业服务实现 */
    @InjectMocks
    private ProducerEnterpriseServiceImpl producerService;

    /** 测试用的产生企业实体 */
    private ProducerEnterprise testEnterprise;

    /**
     * 每次测试前初始化测试数据
     */
    @BeforeEach
    void setUp() {
        testEnterprise = new ProducerEnterprise();
        testEnterprise.setId(1L);
        testEnterprise.setUserId(100L);
        testEnterprise.setEnterpriseName("北京化工有限公司");
        testEnterprise.setCreditCode("91110000MA12345678");
        testEnterprise.setProvince("北京市");
        testEnterprise.setCity("北京市");
        testEnterprise.setAddress("北京市朝阳区XX路100号");
        testEnterprise.setContactPerson("张三");
        testEnterprise.setContactPhone("13800138000");
        testEnterprise.setIndustryType("化工");
        testEnterprise.setAuditStatus(1);  // 已通过审核
        testEnterprise.setStatus(1);
    }

    @Nested
    @DisplayName("获取当前企业信息 getCurrentEnterprise()")
    class GetCurrentEnterprise {

        /**
         * 测试：根据用户ID成功获取企业信息
         */
        @Test
        @DisplayName("成功获取 - 用户关联的企业存在时返回企业信息")
        void shouldReturnEnterpriseWhenExists() {
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            ProducerEnterprise result = producerService.getCurrentEnterprise(100L);

            assertThat(result).isNotNull();
            assertThat(result.getEnterpriseName()).isEqualTo("北京化工有限公司");
            assertThat(result.getUserId()).isEqualTo(100L);
            assertThat(result.getIndustryType()).isEqualTo("化工");
        }

        /**
         * 测试：企业信息未完善时抛出异常
         */
        @Test
        @DisplayName("信息未完善 - 用户未关联企业时抛出 BusinessException")
        void shouldThrowWhenEnterpriseNotFound() {
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            assertThatThrownBy(() -> producerService.getCurrentEnterprise(999L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业信息未完善，请先完善企业信息");
        }
    }

    @Nested
    @DisplayName("更新企业信息 updateEnterprise()")
    class UpdateEnterprise {

        /**
         * 测试：首次完善企业信息（新增模式）
         * 验证创建新记录时审核状态设为待审(0)
         */
        @Test
        @DisplayName("新增企业 - 用户首次完善信息时创建新记录")
        void shouldCreateNewEnterpriseWhenNotExists() {
            // Mock：用户尚未关联企业
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            // 准备 DTO
            ProducerEnterpriseDTO dto = buildTestDTO();

            // 执行更新
            producerService.updateEnterprise(100L, dto);

            // 验证 insert 被调用（新增模式）
            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper, times(1)).insert(captor.capture());
            ProducerEnterprise inserted = captor.getValue();

            // 验证新增记录的关键字段
            assertThat(inserted.getUserId()).isEqualTo(100L);
            assertThat(inserted.getEnterpriseName()).isEqualTo("北京化工有限公司");
            assertThat(inserted.getAuditStatus()).isEqualTo(0);  // 待审核
            assertThat(inserted.getIndustryType()).isEqualTo("化工");

            // 验证没有执行 update
            verify(producerMapper, never()).updateById(any(ProducerEnterprise.class));
        }

        /**
         * 测试：更新已有企业信息（修改模式）
         * 验证审核状态重置为待审(0)
         */
        @Test
        @DisplayName("更新企业 - 已关联企业时更新记录并重置审核状态")
        void shouldUpdateExistingEnterprise() {
            // Mock：用户已关联企业
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            ProducerEnterpriseDTO dto = buildTestDTO();
            dto.setEnterpriseName("北京化工集团（更名）");
            dto.setContactPhone("13900139000");

            // 执行更新
            producerService.updateEnterprise(100L, dto);

            // 验证 updateById 被调用（修改模式）
            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper, times(1)).updateById(captor.capture());
            ProducerEnterprise updated = captor.getValue();

            // 验证审核状态重置
            assertThat(updated.getAuditStatus()).isEqualTo(0);  // 重置为待审核
            assertThat(updated.getEnterpriseName()).isEqualTo("北京化工集团（更名）");

            // 验证没有执行 insert
            verify(producerMapper, never()).insert(any(ProducerEnterprise.class));
        }
    }

    @Nested
    @DisplayName("保存时补齐坐标与省份（表单里没有这两个输入框）")
    class LocationDefaults {

        @Test
        @DisplayName("新增：只填了城市 → 按城市带出坐标，并把省份补成统计口径的简称")
        void shouldDeriveCoordinatesFromCityOnCreate() {
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            ProducerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(null);
            dto.setLatitude(null);
            dto.setProvince(null);
            dto.setCity("石家庄市");

            producerService.updateEnterprise(100L, dto);

            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper).insert(captor.capture());
            ProducerEnterprise saved = captor.getValue();

            // 坐标来自 CityGeoEnum 的石家庄市中心点
            assertThat(saved.getLongitude()).isEqualByComparingTo("114.5149");
            assertThat(saved.getLatitude()).isEqualByComparingTo("38.0428");
            // 省份用简称而不是"河北省" —— 统计模块按 {"北京","天津","河北"} 等值匹配，带后缀就会被漏算
            assertThat(saved.getProvince()).isEqualTo("河北");
        }

        @Test
        @DisplayName("更新：库中原有精确坐标不能被城市中心点覆盖")
        void shouldKeepExistingPreciseCoordinatesOnUpdate() {
            // 库里已经有一条精确坐标（例如将来由地图选点写入，或种子数据）
            testEnterprise.setLongitude(new BigDecimal("116.2157000"));
            testEnterprise.setLatitude(new BigDecimal("39.9100000"));
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            ProducerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(null);   // 表单不提交坐标
            dto.setLatitude(null);

            producerService.updateEnterprise(100L, dto);

            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper).updateById(captor.capture());
            ProducerEnterprise updated = captor.getValue();

            // 关键：绝不能被"北京市中心点"（116.4074/39.9042）顶掉，
            // 否则会把有意义的厂址坐标降级成城市中心点，同城路线直接变成 0 公里
            assertThat(updated.getLongitude()).isEqualByComparingTo("116.2157000");
            assertThat(updated.getLatitude()).isEqualByComparingTo("39.9100000");
        }

        @Test
        @DisplayName("调用方显式传入坐标时以传入值为准")
        void shouldPreferExplicitCoordinates() {
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            ProducerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(new BigDecimal("114.5200"));
            dto.setLatitude(new BigDecimal("38.0500"));

            producerService.updateEnterprise(100L, dto);

            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper).updateById(captor.capture());
            assertThat(captor.getValue().getLongitude()).isEqualByComparingTo("114.5200");
        }

        @Test
        @DisplayName("城市不认识时（京津冀以外/为空）不报错，坐标保持原样")
        void shouldNotFailWhenCityUnknown() {
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            ProducerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(null);
            dto.setLatitude(null);
            dto.setProvince(null);
            dto.setCity("上海市");

            producerService.updateEnterprise(100L, dto);

            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper).insert(captor.capture());
            ProducerEnterprise saved = captor.getValue();

            assertThat(saved.getLongitude()).isNull();
            assertThat(saved.getLatitude()).isNull();
            assertThat(saved.getProvince()).isNull();
            // 但企业本身必须照常保存成功
            assertThat(saved.getEnterpriseName()).isEqualTo("北京化工有限公司");
        }
    }

    @Nested
    @DisplayName("按ID查询企业信息 getEnterpriseById()")
    class GetEnterpriseById {

        /**
         * 测试：按企业ID成功查询
         */
        @Test
        @DisplayName("成功查询 - 企业存在时返回企业信息")
        void shouldReturnEnterpriseById() {
            when(producerMapper.selectById(1L)).thenReturn(testEnterprise);

            ProducerEnterprise result = producerService.getEnterpriseById(1L);

            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo(1L);
            assertThat(result.getEnterpriseName()).isEqualTo("北京化工有限公司");
        }

        /**
         * 测试：查询不存在的企业ID
         * 验证抛出 BusinessException
         */
        @Test
        @DisplayName("企业不存在 - 查询不存在的ID时抛出异常")
        void shouldThrowWhenIdNotFound() {
            when(producerMapper.selectById(999L)).thenReturn(null);

            assertThatThrownBy(() -> producerService.getEnterpriseById(999L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业不存在");
        }
    }

    @Nested
    @DisplayName("管理端审核产生企业 auditEnterprise()")
    class AuditEnterprise {

        /**
         * 测试：审核通过按主键精准更新，状态写为 1（已通过）
         */
        @Test
        @DisplayName("审核通过 - 按企业ID定位并写入状态1")
        void shouldApproveById() {
            testEnterprise.setAuditStatus(0);
            when(producerMapper.selectById(1L)).thenReturn(testEnterprise);

            boolean audited = producerService.auditEnterprise(1L, AuditStatusEnum.APPROVED);

            assertThat(audited).isTrue();
            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper).updateById(captor.capture());
            assertThat(captor.getValue().getAuditStatus()).isEqualTo(AuditStatusEnum.APPROVED.getCode());
        }

        /**
         * 测试：审核驳回，状态写为 2（已驳回）
         */
        @Test
        @DisplayName("审核驳回 - 按企业ID定位并写入状态2")
        void shouldRejectById() {
            testEnterprise.setAuditStatus(0);
            when(producerMapper.selectById(1L)).thenReturn(testEnterprise);

            boolean audited = producerService.auditEnterprise(1L, AuditStatusEnum.REJECTED);

            assertThat(audited).isTrue();
            ArgumentCaptor<ProducerEnterprise> captor = ArgumentCaptor.forClass(ProducerEnterprise.class);
            verify(producerMapper).updateById(captor.capture());
            assertThat(captor.getValue().getAuditStatus()).isEqualTo(AuditStatusEnum.REJECTED.getCode());
        }

        /**
         * 测试：企业不存在时返回 false 且不写库
         * <p>
         * 注意与 {@code getEnterpriseById} 的区别：那是"查询"，不存在要抛异常；
         * 这里是"审核"，不存在只是没审到，用返回值表达，好让 Controller 维持既有响应契约。
         */
        @Test
        @DisplayName("企业不存在 - 返回 false 且不写库")
        void shouldReturnFalseWhenNotFound() {
            when(producerMapper.selectById(999L)).thenReturn(null);

            boolean audited = producerService.auditEnterprise(999L, AuditStatusEnum.APPROVED);

            assertThat(audited).isFalse();
            verify(producerMapper, never()).updateById(any(ProducerEnterprise.class));
        }
    }

    // ==================== 辅助方法 ====================

    /**
     * 构建测试用的产生企业 DTO
     *
     * @return ProducerEnterpriseDTO 测试数据
     */
    private ProducerEnterpriseDTO buildTestDTO() {
        ProducerEnterpriseDTO dto = new ProducerEnterpriseDTO();
        dto.setEnterpriseName("北京化工有限公司");
        dto.setCreditCode("91110000MA12345678");
        dto.setProvince("北京市");
        dto.setCity("北京市");
        dto.setAddress("北京市朝阳区XX路100号");
        dto.setContactPerson("张三");
        dto.setContactPhone("13800138000");
        dto.setIndustryType("化工");
        dto.setLongitude(new BigDecimal("116.4074"));
        dto.setLatitude(new BigDecimal("39.9042"));
        return dto;
    }
}
