package com.solidwaste.enterprise.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DisposerEnterpriseServiceImpl 单元测试
 * <p>
 * 测试处置企业信息管理的核心功能：
 * <ul>
 *   <li>根据用户ID获取企业信息（验证 Redis 缓存逻辑）</li>
 *   <li>企业信息的新增与更新（审核状态重置 + 缓存清除）</li>
 *   <li>根据ID查询企业公开信息</li>
 *   <li>异常场景覆盖</li>
 * </ul>
 * <p>
 * 注意：Redis 缓存通过 Spring Cache 注解实现，单元测试不加载 Spring 上下文，
 * 故不验证实际的缓存行为，仅验证业务逻辑的正确性。
 * 缓存的正确性需通过集成测试验证。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DisposerEnterpriseServiceImpl 单元测试")
class DisposerEnterpriseServiceImplTest {

    /** 处置企业 Mapper */
    @Mock
    private DisposerEnterpriseMapper disposerMapper;

    /**
     * Spring 缓存管理器 —— 审核后需要编程式清缓存，因此本类依赖它
     * <p>
     * 只有审核相关的测试会 stub 它；其余测试不使用，也不会因此失败
     * （未使用的 mock 对象是允许的，未被使用的 <b>stubbing</b> 才会被严格模式判为失败）。
     */
    @Mock
    private CacheManager cacheManager;

    /** 被测试的处置企业服务实现 */
    @InjectMocks
    private DisposerEnterpriseServiceImpl disposerService;

    /** 测试用的处置企业实体 */
    private DisposerEnterprise testEnterprise;

    /**
     * 每次测试前初始化测试数据
     */
    @BeforeEach
    void setUp() {
        testEnterprise = new DisposerEnterprise();
        testEnterprise.setId(1L);
        testEnterprise.setUserId(200L);
        testEnterprise.setEnterpriseName("北京绿源环保处置有限公司");
        testEnterprise.setCreditCode("91110000MA87654321");
        testEnterprise.setProvince("北京市");
        testEnterprise.setCity("北京市");
        testEnterprise.setAddress("北京市通州区XX路200号");
        testEnterprise.setContactPerson("李四");
        testEnterprise.setContactPhone("13900139000");
        testEnterprise.setDisposalCapacity(new BigDecimal("50000.00"));  // 年处置能力5万吨
        testEnterprise.setDisposalTypes("1,2,3");  // 可处置3种固废类型
        testEnterprise.setAuditStatus(1);  // 已通过审核
        testEnterprise.setStatus(1);
    }

    @Nested
    @DisplayName("获取当前处置企业信息 getCurrentEnterprise()")
    class GetCurrentEnterprise {

        /**
         * 测试：根据用户ID成功获取企业信息
         * <p>
         * 此时方法上有 @Cacheable 注解，但单元测试不加载 Spring Cache 基础设施，
         * 仅验证 Mapper 调用和返回值正确性。
         */
        @Test
        @DisplayName("成功获取 - 用户关联的企业存在时返回企业信息")
        void shouldReturnEnterpriseWhenExists() {
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            DisposerEnterprise result = disposerService.getCurrentEnterprise(200L);

            assertThat(result).isNotNull();
            assertThat(result.getEnterpriseName()).isEqualTo("北京绿源环保处置有限公司");
            assertThat(result.getUserId()).isEqualTo(200L);
            assertThat(result.getDisposalCapacity()).isEqualByComparingTo(new BigDecimal("50000.00"));
            assertThat(result.getDisposalTypes()).isEqualTo("1,2,3");
        }

        /**
         * 测试：企业信息未完善时抛出异常
         */
        @Test
        @DisplayName("信息未完善 - 用户未关联企业时抛出 BusinessException")
        void shouldThrowWhenEnterpriseNotFound() {
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            assertThatThrownBy(() -> disposerService.getCurrentEnterprise(999L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业信息未完善，请先完善企业信息");
        }
    }

    @Nested
    @DisplayName("更新处置企业信息 updateEnterprise()")
    class UpdateEnterprise {

        /**
         * 测试：首次完善企业信息（新增模式）
         * 验证创建新记录时审核状态设为待审(0)，并填写处置能力等特有字段
         */
        @Test
        @DisplayName("新增企业 - 用户首次完善信息时创建新记录")
        void shouldCreateNewEnterpriseWhenNotExists() {
            // Mock：用户尚未关联企业
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            DisposerEnterpriseDTO dto = buildTestDTO();

            // 执行更新
            disposerService.updateEnterprise(200L, dto);

            // 验证 insert 被调用
            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper, times(1)).insert(captor.capture());
            DisposerEnterprise inserted = captor.getValue();

            // 验证核心字段
            assertThat(inserted.getUserId()).isEqualTo(200L);
            assertThat(inserted.getEnterpriseName()).isEqualTo("北京绿源环保处置有限公司");
            assertThat(inserted.getAuditStatus()).isEqualTo(0);  // 待审核
            assertThat(inserted.getDisposalCapacity()).isEqualByComparingTo(new BigDecimal("50000.00"));
            assertThat(inserted.getDisposalTypes()).isEqualTo("1,2,3");
        }

        /**
         * 测试：更新已有企业信息（修改模式）
         * <p>
         * 验证更新时审核状态重置为待审(0)，且不覆盖 id/userId/createTime 等关键字段。
         * 方法上有 @CacheEvict 注解，单元测试中仅验证业务逻辑。
         */
        @Test
        @DisplayName("更新企业 - 已关联企业时更新记录并重置审核状态")
        void shouldUpdateExistingEnterprise() {
            // Mock：用户已关联企业（审核状态为已通过）
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            // 修改企业名称和处置能力
            DisposerEnterpriseDTO dto = buildTestDTO();
            dto.setEnterpriseName("北京绿源环保处置集团（更名）");
            dto.setDisposalCapacity(new BigDecimal("80000.00"));  // 提升至8万吨

            // 执行更新
            disposerService.updateEnterprise(200L, dto);

            // 验证 updateById 被调用
            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper, times(1)).updateById(captor.capture());
            DisposerEnterprise updated = captor.getValue();

            // 验证审核状态重置
            assertThat(updated.getAuditStatus()).isEqualTo(0);  // 重置为待审核
            assertThat(updated.getEnterpriseName()).isEqualTo("北京绿源环保处置集团（更名）");

            // 验证没有执行 insert
            verify(disposerMapper, never()).insert(any(DisposerEnterprise.class));
        }
    }

    @Nested
    @DisplayName("保存时补齐坐标与省份（表单里没有这两个输入框）")
    class LocationDefaults {

        @Test
        @DisplayName("新增：只填了城市 → 按城市带出坐标，并把省份补成统计口径的简称")
        void shouldDeriveCoordinatesFromCityOnCreate() {
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            DisposerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(null);
            dto.setLatitude(null);
            dto.setProvince(null);
            dto.setCity("天津市");

            disposerService.updateEnterprise(200L, dto);

            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper).insert(captor.capture());
            DisposerEnterprise saved = captor.getValue();

            assertThat(saved.getLongitude()).isEqualByComparingTo("117.1901");
            assertThat(saved.getLatitude()).isEqualByComparingTo("39.1252");
            // 省份用简称："天津"而不是"天津市"，否则统计模块的地区分布会漏掉这家企业
            assertThat(saved.getProvince()).isEqualTo("天津");
        }

        @Test
        @DisplayName("更新：库中原有精确坐标不能被城市中心点覆盖（否则运输路线会退化成 0 公里）")
        void shouldKeepExistingPreciseCoordinatesOnUpdate() {
            testEnterprise.setLongitude(new BigDecimal("117.3520000"));
            testEnterprise.setLatitude(new BigDecimal("39.1020000"));
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            DisposerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(null);   // 表单不提交坐标
            dto.setLatitude(null);

            disposerService.updateEnterprise(200L, dto);

            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper).updateById(captor.capture());
            DisposerEnterprise updated = captor.getValue();

            assertThat(updated.getLongitude()).isEqualByComparingTo("117.3520000");
            assertThat(updated.getLatitude()).isEqualByComparingTo("39.1020000");
        }

        @Test
        @DisplayName("省份带上后缀也会被归一化：'北京市' → '北京'")
        void shouldNormalizeProvinceSuffix() {
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(testEnterprise);

            DisposerEnterpriseDTO dto = buildTestDTO(); // 夹具里的 province 正是"北京市"
            disposerService.updateEnterprise(200L, dto);

            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper).updateById(captor.capture());
            assertThat(captor.getValue().getProvince()).isEqualTo("北京");
        }

        @Test
        @DisplayName("城市不认识时（京津冀以外/为空）不报错，坐标保持原样")
        void shouldNotFailWhenCityUnknown() {
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            DisposerEnterpriseDTO dto = buildTestDTO();
            dto.setLongitude(null);
            dto.setLatitude(null);
            dto.setProvince(null);
            dto.setCity(null);

            disposerService.updateEnterprise(200L, dto);

            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper).insert(captor.capture());
            assertThat(captor.getValue().getLongitude()).isNull();
            assertThat(captor.getValue().getProvince()).isNull();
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
            when(disposerMapper.selectById(1L)).thenReturn(testEnterprise);

            DisposerEnterprise result = disposerService.getEnterpriseById(1L);

            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo(1L);
            assertThat(result.getEnterpriseName()).isEqualTo("北京绿源环保处置有限公司");
            assertThat(result.getCreditCode()).isEqualTo("91110000MA87654321");
        }

        /**
         * 测试：查询不存在的企业ID
         */
        @Test
        @DisplayName("企业不存在 - 查询不存在的ID时抛出异常")
        void shouldThrowWhenIdNotFound() {
            when(disposerMapper.selectById(999L)).thenReturn(null);

            assertThatThrownBy(() -> disposerService.getEnterpriseById(999L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业不存在");
        }
    }

    @Nested
    @DisplayName("管理端审核处置企业 auditEnterprise()")
    class AuditEnterprise {

        /**
         * 测试：审核通过时，状态被覆盖写为「已通过」，且<b>两个维度</b>的缓存都被清掉
         * <p>
         * 这是缓存缺陷的核心回归用例：只清 userId 维度会让公开详情页一直显示待审核。
         */
        @Test
        @DisplayName("审核通过 - 写入状态1 且同时清除 id / userId 两个维度的缓存")
        void shouldApproveAndEvictBothCacheDimensions() {
            Cache cache = mock(Cache.class);
            when(disposerMapper.selectById(1L)).thenReturn(testEnterprise);
            when(cacheManager.getCache("enterprise")).thenReturn(cache);

            boolean audited = disposerService.auditEnterprise(1L, AuditStatusEnum.APPROVED);

            assertThat(audited).isTrue();
            // 状态被覆盖写为 1（已通过）
            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper).updateById(captor.capture());
            assertThat(captor.getValue().getAuditStatus()).isEqualTo(AuditStatusEnum.APPROVED.getCode());
            // 两个维度的缓存都必须清：testEnterprise 的 id=1、userId=200
            verify(cache).evict("disposer:id:1");
            verify(cache).evict("disposer:userId:200");
        }

        /**
         * 测试：审核驳回同样清两个维度（驳回也是审核结论，企业端必须立刻看到）
         */
        @Test
        @DisplayName("审核驳回 - 写入状态2 且同样清除两个维度的缓存")
        void shouldRejectAndEvictBothCacheDimensions() {
            Cache cache = mock(Cache.class);
            when(disposerMapper.selectById(1L)).thenReturn(testEnterprise);
            when(cacheManager.getCache("enterprise")).thenReturn(cache);

            boolean audited = disposerService.auditEnterprise(1L, AuditStatusEnum.REJECTED);

            assertThat(audited).isTrue();
            ArgumentCaptor<DisposerEnterprise> captor = ArgumentCaptor.forClass(DisposerEnterprise.class);
            verify(disposerMapper).updateById(captor.capture());
            assertThat(captor.getValue().getAuditStatus()).isEqualTo(AuditStatusEnum.REJECTED.getCode());
            verify(cache).evict("disposer:id:1");
            verify(cache).evict("disposer:userId:200");
        }

        /**
         * 测试：企业不存在时返回 false，<b>不写库也不清缓存</b>
         * <p>
         * 用返回值而不是异常表达"不存在"，是为了让 Controller 保持
         * 「HTTP 200 + message=企业不存在」的既有契约。
         */
        @Test
        @DisplayName("企业不存在 - 返回 false 且不写库、不清缓存")
        void shouldReturnFalseAndTouchNothingWhenNotFound() {
            when(disposerMapper.selectById(999L)).thenReturn(null);

            boolean audited = disposerService.auditEnterprise(999L, AuditStatusEnum.APPROVED);

            assertThat(audited).isFalse();
            verify(disposerMapper, never()).updateById(any(DisposerEnterprise.class));
            // 不存在就没必要动缓存；也确保不会去 getCache 之后再清一个不存在的键
            verify(cacheManager, never()).getCache(anyString());
        }

        /**
         * 测试：实体没有绑定 userId（历史脏数据）时只清 id 维度，不能拼出 "null" 键
         */
        @Test
        @DisplayName("userId 为空 - 只清 id 维度，不生成 null 缓存键")
        void shouldOnlyEvictIdDimensionWhenUserIdIsNull() {
            testEnterprise.setUserId(null);
            Cache cache = mock(Cache.class);
            when(disposerMapper.selectById(1L)).thenReturn(testEnterprise);
            when(cacheManager.getCache("enterprise")).thenReturn(cache);

            disposerService.auditEnterprise(1L, AuditStatusEnum.APPROVED);

            verify(cache).evict("disposer:id:1");
            verify(cache, never()).evict("disposer:userId:null");
        }

        /**
         * 测试：缓存区域不可用时降级为"只写库"，不能因为清缓存失败而让审核整体失败
         * <p>
         * 审核结果已经落库，此时抛异常会让管理员以为操作失败，是更糟的结果。
         */
        @Test
        @DisplayName("缓存区域缺失 - 审核仍然成功，不抛异常")
        void shouldStillSucceedWhenCacheRegionMissing() {
            when(disposerMapper.selectById(1L)).thenReturn(testEnterprise);
            when(cacheManager.getCache("enterprise")).thenReturn(null);

            boolean audited = disposerService.auditEnterprise(1L, AuditStatusEnum.APPROVED);

            assertThat(audited).isTrue();
            verify(disposerMapper).updateById(any(DisposerEnterprise.class));
        }
    }

    // ==================== 辅助方法 ====================
    /**
     * 构建测试用的处置企业 DTO
     *
     * @return DisposerEnterpriseDTO 测试数据
     */
    private DisposerEnterpriseDTO buildTestDTO() {
        DisposerEnterpriseDTO dto = new DisposerEnterpriseDTO();
        dto.setEnterpriseName("北京绿源环保处置有限公司");
        dto.setCreditCode("91110000MA87654321");
        dto.setProvince("北京市");
        dto.setCity("北京市");
        dto.setAddress("北京市通州区XX路200号");
        dto.setContactPerson("李四");
        dto.setContactPhone("13900139000");
        dto.setDisposalCapacity(new BigDecimal("50000.00"));
        dto.setDisposalTypes("1,2,3");
        dto.setLongitude(new BigDecimal("116.6500"));
        dto.setLatitude(new BigDecimal("39.9000"));
        return dto;
    }
}
