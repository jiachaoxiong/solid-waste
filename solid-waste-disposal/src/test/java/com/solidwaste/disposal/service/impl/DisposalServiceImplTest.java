package com.solidwaste.disposal.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.common.enums.OrderStatusEnum;
import com.solidwaste.disposal.dto.DisposalOrderVO;
import com.solidwaste.disposal.dto.DisposalPlanDTO;
import com.solidwaste.disposal.dto.MarketQueryDTO;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.waste.dto.WasteDetailVO;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * DisposalServiceImpl 单元测试
 * <p>
 * 测试处置业务服务的核心逻辑，包括浏览固废市场、提交处置方案、订单管理和状态变更。
 * 使用 Mockito 模拟所有 Mapper 层依赖。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("处置业务服务实现 - 单元测试")
class DisposalServiceImplTest {

    @Mock
    private WasteInfoMapper wasteInfoMapper;

    @Mock
    private WasteCategoryMapper categoryMapper;

    @Mock
    private DisposalOrderMapper orderMapper;

    @Mock
    private ProducerEnterpriseMapper producerMapper;

    @Mock
    private DisposerEnterpriseMapper disposerMapper;

    @InjectMocks
    private DisposalServiceImpl disposalService;

    /**
     * 预热 MyBatis-Plus 实体元信息（TableInfo / lambda 缓存）
     * <p>
     * submitPlan 使用 {@code LambdaUpdateWrapper} 做条件更新以实现并发安全抢单，
     * 该 Wrapper 在构建（set/eq 引用实体方法）时要求实体已注册 TableInfo，
     * 否则抛 {@code MybatisPlusException: can not find lambda cache for this entity}。
     * 纯 Mockito 单测不经过 MyBatis 启动流程，故在此手动初始化。
     */
    @BeforeAll
    static void initMybatisPlusTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WasteInfo.class);
        TableInfoHelper.initTableInfo(assistant, DisposalOrder.class);
    }

    // ==================== 浏览固废市场测试 ====================

    @Nested
    @DisplayName("浏览固废市场 - browseMarket")
    class BrowseMarketTests {

        @Test
        @DisplayName("应该返回待处置固废的分页列表")
        void shouldReturnPagedMarketWaste() {
            // Given
            MarketQueryDTO query = new MarketQueryDTO();
            query.setPage(1);
            query.setSize(10);

            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setCategoryId(10L);
            waste.setProducerId(5L);
            waste.setWasteName("建筑渣土");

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
            when(producerMapper.selectById(5L)).thenReturn(enterprise);

            // When
            PageResult<WasteDetailVO> result = disposalService.browseMarket(query);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getTotal()).isEqualTo(1);
            assertThat(result.getRecords()).hasSize(1);
        }

        @Test
        @DisplayName("市场查询应只返回状态为待处置的固废")
        void shouldOnlyReturnAvailableWaste() {
            // Given
            MarketQueryDTO query = new MarketQueryDTO();
            query.setPage(1);
            query.setSize(10);

            @SuppressWarnings("unchecked")
            Page<WasteInfo> mockPage = mock(Page.class);
            when(mockPage.getTotal()).thenReturn(0L);
            when(mockPage.getRecords()).thenReturn(List.of());
            when(wasteInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                    .thenReturn(mockPage);

            // When
            PageResult<WasteDetailVO> result = disposalService.browseMarket(query);

            // Then
            assertThat(result.getRecords()).isEmpty();
        }
    }

    // ==================== 提交处置方案测试 ====================

    @Nested
    @DisplayName("提交处置方案 - submitPlan")
    class SubmitPlanTests {

        @Test
        @DisplayName("应该成功提交处置方案并创建订单")
        void shouldSubmitPlanSuccessfully() {
            // Given：准备固废信息
            Long disposerUserId = 100L;
            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setProducerId(5L);
            waste.setStatus(1); // 待处置

            when(wasteInfoMapper.selectById(1L)).thenReturn(waste);
            // ★ 原子占用固废：条件更新影响 1 行表示抢单成功
            when(wasteInfoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

            // 处置企业存在且已通过入驻审核（接单要求 auditStatus = 1）
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(disposerUserId);
            disposer.setEnterpriseName("北京环保科技公司");
            disposer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            // 插入订单成功
            when(orderMapper.insert(any(DisposalOrder.class))).thenReturn(1);

            // 关联查询用于VO填充
            when(wasteInfoMapper.selectById(waste.getId())).thenReturn(waste);
            ProducerEnterprise producer = new ProducerEnterprise();
            producer.setId(5L);
            producer.setEnterpriseName("产生企业");
            when(producerMapper.selectById(5L)).thenReturn(producer);
            when(disposerMapper.selectById(50L)).thenReturn(disposer);

            DisposalPlanDTO dto = new DisposalPlanDTO();
            dto.setWasteId(1L);
            dto.setDisposalMethod("资源化利用");
            dto.setPlanContent("将建筑渣土加工为再生骨料");
            dto.setQuotedPrice(new BigDecimal("5000"));
            dto.setAgreedQuantity(new BigDecimal("100"));
            dto.setEstimatedDays(7);
            dto.setPlanRemark("需提前一天预约进场");
            dto.setDeclaredDistance(new BigDecimal("25.5"));

            // When
            DisposalOrderVO result = disposalService.submitPlan(disposerUserId, dto);

            // Then：验证订单创建
            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).insert(captor.capture());
            DisposalOrder order = captor.getValue();

            assertThat(order.getWasteId()).isEqualTo(1L);
            assertThat(order.getProducerId()).isEqualTo(5L);
            assertThat(order.getDisposerId()).isEqualTo(50L);
            assertThat(order.getStatus()).isEqualTo(OrderStatusEnum.PENDING.getCode());
            assertThat(order.getOrderNo()).startsWith("SW");
            assertThat(order.getQuotedPrice()).isEqualTo(new BigDecimal("5000"));

            // V3/V4 补的字段必须逐个落到实体上。
            // submitPlan 是**逐个 setter 赋值**（不像别处用 BeanUtil.copyProperties），
            // DTO 每加一个字段就得同步加一行 —— 漏了不会报错，只会表现为"前端填了、库里没有值"。
            assertThat(order.getEstimatedDays()).isEqualTo(7);
            assertThat(order.getPlanRemark()).isEqualTo("需提前一天预约进场");
            assertThat(order.getDeclaredDistance()).isEqualByComparingTo("25.5");

            // 验证通过「条件更新」原子占用固废（而不是先查后改，避免并发重复接单）
            verify(wasteInfoMapper).update(isNull(), any(LambdaUpdateWrapper.class));

            // 验证返回VO
            assertThat(result).isNotNull();
        }

        /**
         * 未通过入驻审核的处置企业不得接单。
         * <p>
         * 修复前 {@code submitPlan} 完全不读 {@code auditStatus} ——
         * 任何刚注册（待审核）甚至已被驳回的企业都能直接接单，
         * 「企业入驻审核」在业务链路上等于不存在。
         * <p>
         * 反事实：去掉 {@code AuditStatusEnum.isApproved} 校验 → 这组用例全部失败。
         */
        @ParameterizedTest
        @NullSource
        @ValueSource(ints = {0, 2, 99})
        @DisplayName("未通过审核（待审/驳回/脏值/null）的处置企业接单应被拒绝（403）")
        void shouldRejectSubmitPlanWhenDisposerNotApproved(Integer auditStatus) {
            Long disposerUserId = 100L;
            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setStatus(1);
            waste.setProducerId(5L);
            when(wasteInfoMapper.selectById(1L)).thenReturn(waste);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(disposerUserId);
            disposer.setAuditStatus(auditStatus);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            DisposalPlanDTO dto = new DisposalPlanDTO();
            dto.setWasteId(1L);
            dto.setAgreedQuantity(new BigDecimal("100"));

            assertThatThrownBy(() -> disposalService.submitPlan(disposerUserId, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("尚未通过入驻审核")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);

            // 关键：被拒绝时既不能占用固废、也不能创建订单
            verify(wasteInfoMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
            verify(orderMapper, never()).insert(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("并发接单：条件更新影响 0 行时应拒绝，且不得创建订单")
        void shouldRejectWhenWasteAlreadyClaimedByOthers() {
            // Given：固废可接，但另一个事务已抢先把它占用（条件更新 0 行）
            Long disposerUserId = 100L;
            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setProducerId(5L);
            waste.setStatus(1);

            when(wasteInfoMapper.selectById(1L)).thenReturn(waste);
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(disposerUserId);
            // 已通过审核：否则会先被审核校验拦下，测不到「已被他人接单」这条分支
            disposer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);
            when(wasteInfoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(0);

            DisposalPlanDTO dto = new DisposalPlanDTO();
            dto.setWasteId(1L);
            dto.setDisposalMethod("资源化利用");
            dto.setPlanContent("方案");
            dto.setQuotedPrice(new BigDecimal("5000"));
            dto.setAgreedQuantity(new BigDecimal("100"));

            // When & Then：必须失败，且绝不能落订单
            assertThatThrownBy(() -> disposalService.submitPlan(disposerUserId, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("该固废信息已被其他企业接单");
            verify(orderMapper, never()).insert(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("固废已失效时应抛出BusinessException")
        void shouldThrowExceptionWhenWasteInvalid() {
            // Given：固废状态不是待处置(1)
            Long disposerUserId = 100L;
            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setStatus(2); // 已处置中

            when(wasteInfoMapper.selectById(1L)).thenReturn(waste);

            DisposalPlanDTO dto = new DisposalPlanDTO();
            dto.setWasteId(1L);
            dto.setDisposalMethod("回收");
            dto.setPlanContent("方案");
            dto.setQuotedPrice(BigDecimal.ONE);
            dto.setAgreedQuantity(BigDecimal.ONE);

            // When & Then
            assertThatThrownBy(() -> disposalService.submitPlan(disposerUserId, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("该固废信息已失效或已被接单");

            verify(orderMapper, never()).insert(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("处置企业信息不完善时应抛出BusinessException")
        void shouldThrowExceptionWhenDisposerNotComplete() {
            // Given
            Long disposerUserId = 100L;
            WasteInfo waste = new WasteInfo();
            waste.setId(1L);
            waste.setStatus(1);

            when(wasteInfoMapper.selectById(1L)).thenReturn(waste);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            DisposalPlanDTO dto = new DisposalPlanDTO();
            dto.setWasteId(1L);
            dto.setDisposalMethod("回收");
            dto.setPlanContent("方案");
            dto.setQuotedPrice(BigDecimal.ONE);
            dto.setAgreedQuantity(BigDecimal.ONE);

            // When & Then
            assertThatThrownBy(() -> disposalService.submitPlan(disposerUserId, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("请先完善企业信息");

            verify(orderMapper, never()).insert(any(DisposalOrder.class));
        }
    }

    // ==================== 订单详情测试 ====================

    @Nested
    @DisplayName("查询订单详情 - getOrderDetail")
    class GetOrderDetailTests {

        @Test
        @DisplayName("应该返回订单详情及关联信息")
        void shouldReturnOrderDetail() {
            // Given
            Long orderId = 1L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setOrderNo("SW202608041000001234");
            order.setWasteId(10L);
            order.setProducerId(5L);
            order.setDisposerId(50L);
            order.setStatus(OrderStatusEnum.PENDING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            WasteInfo waste = new WasteInfo();
            waste.setId(10L);
            waste.setWasteName("建筑渣土");
            when(wasteInfoMapper.selectById(10L)).thenReturn(waste);

            ProducerEnterprise producer = new ProducerEnterprise();
            producer.setId(5L);
            producer.setEnterpriseName("北京建筑公司");
            when(producerMapper.selectById(5L)).thenReturn(producer);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setEnterpriseName("天津环保科技");
            when(disposerMapper.selectById(50L)).thenReturn(disposer);

            // 归属校验：当前登录用户(3L)绑定企业5，正是该订单的产废方
            ProducerEnterprise me = new ProducerEnterprise();
            me.setId(5L);
            me.setUserId(3L);
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(me);

            // When
            DisposalOrderVO result = disposalService.getOrderDetail(orderId, 3L);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getOrderNo()).isEqualTo("SW202608041000001234");
            assertThat(result.getWasteName()).isEqualTo("建筑渣土");
            assertThat(result.getProducerName()).isEqualTo("北京建筑公司");
            assertThat(result.getDisposerName()).isEqualTo("天津环保科技");
            assertThat(result.getStatusDesc()).isEqualTo("待确认");
        }

        @Test
        @DisplayName("订单不存在时应抛出BusinessException")
        void shouldThrowExceptionWhenOrderNotFound() {
            // Given
            Long orderId = 999L;
            when(orderMapper.selectById(orderId)).thenReturn(null);

            // When & Then
            assertThatThrownBy(() -> disposalService.getOrderDetail(orderId, 3L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("订单不存在");
        }

        @Test
        @DisplayName("越权查看：非订单参与方应被拒绝（403）")
        void shouldRejectDetailWhenNotParticipant() {
            // Given：订单的产废方为企业5、处置方为企业50，而当前登录用户绑定企业99
            Long orderId = 1L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(5L);
            order.setDisposerId(50L);
            order.setStatus(OrderStatusEnum.PENDING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            ProducerEnterprise otherProducer = new ProducerEnterprise();
            otherProducer.setId(99L);
            otherProducer.setUserId(3L);
            when(producerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(otherProducer);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

            // When & Then
            assertThatThrownBy(() -> disposalService.getOrderDetail(orderId, 3L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权查看此订单")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);
        }
    }

    // ==================== 确认订单测试 ====================

    @Nested
    @DisplayName("确认处置方案 - confirmOrder")
    class ConfirmOrderTests {

        @Test
        @DisplayName("应该成功确认待确认状态的订单")
        void shouldConfirmOrderSuccessfully() {
            // Given
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setStatus(OrderStatusEnum.PENDING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            // When
            disposalService.confirmOrder(orderId, producerId);

            // Then：状态应变为已确认
            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(OrderStatusEnum.CONFIRMED.getCode());
        }

        @Test
        @DisplayName("非本企业的订单确认时应抛出BusinessException")
        void shouldThrowExceptionWhenNotOwnedByProducer() {
            // Given：订单属于企业5，但企业99尝试确认
            Long orderId = 1L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(5L); // 属于企业5

            when(orderMapper.selectById(orderId)).thenReturn(order);

            // When & Then：企业99无权操作
            assertThatThrownBy(() -> disposalService.confirmOrder(orderId, 99L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权操作此订单");

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("非待确认状态的订单确认时应抛出BusinessException")
        void shouldThrowExceptionWhenNotPending() {
            // Given：订单状态已是已确认
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setStatus(OrderStatusEnum.CONFIRMED.getCode()); // 已确认

            when(orderMapper.selectById(orderId)).thenReturn(order);

            // When & Then
            assertThatThrownBy(() -> disposalService.confirmOrder(orderId, producerId))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("订单状态不正确，无法确认");
        }
    }

    // ==================== 完成订单测试 ====================

    @Nested
    @DisplayName("完成处置订单 - completeOrder")
    class CompleteOrderTests {

        @Test
        @DisplayName("应该成功完成订单并记录评分和评价")
        void shouldCompleteOrderWithRating() {
            // Given：状态机要求必须先由处置方推进到「处置中」，产废方才能确认完成
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.DISPOSING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            WasteInfo waste = new WasteInfo();
            waste.setId(10L);
            waste.setStatus(2);
            when(wasteInfoMapper.selectById(10L)).thenReturn(waste);
            when(wasteInfoMapper.updateById(any(WasteInfo.class))).thenReturn(1);

            // When
            disposalService.completeOrder(orderId, producerId, 5, "服务很好");

            // Then：订单状态应为已完成
            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            DisposalOrder updated = captor.getValue();
            assertThat(updated.getStatus()).isEqualTo(OrderStatusEnum.COMPLETED.getCode());
            assertThat(updated.getRating()).isEqualTo(5);
            assertThat(updated.getRemark()).isEqualTo("服务很好");
            assertThat(updated.getCompleteTime()).isNotNull();

            // 固废状态应为已处置
            verify(wasteInfoMapper).updateById(any(WasteInfo.class));
        }

        /**
         * 以下三组用例锁住「状态机服务端校验」—— 修复前 completeOrder 只校验归属，
         * 任意状态（含已取消）的订单都能被置为已完成，等于产废方可以把已取消的交易「复活」。
         * <p>
         * 反事实：把 {@code assertTransitionAllowed} 调用去掉 → 这三组用例全部失败。
         */
        @Test
        @DisplayName("已取消的订单不得被置为已完成（否则等于复活一笔已取消的交易）")
        void shouldRejectCompletingCancelledOrder() {
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.CANCELLED.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            assertThatThrownBy(() -> disposalService.completeOrder(orderId, producerId, 5, "评价"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不能变更为「已完成」")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(409);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
            verify(wasteInfoMapper, never()).updateById(any(WasteInfo.class));
        }

        @Test
        @DisplayName("跳过「处置中」直接完成应被拒绝（跳级）")
        void shouldRejectSkippingDisposingStage() {
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.CONFIRMED.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            assertThatThrownBy(() -> disposalService.completeOrder(orderId, producerId, 5, "评价"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不能变更为「已完成」")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(409);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("已完成的订单不得被重复完成（终态不可迁移）")
        void shouldRejectCompletingAlreadyCompletedOrder() {
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.COMPLETED.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            assertThatThrownBy(() -> disposalService.completeOrder(orderId, producerId, 4, "改评价"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(409);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        /**
         * 评分范围校验 —— 修复前 rating 原样落库，越界值会把 avgRating 统计拉成离谱数字。
         */
        @ParameterizedTest
        @ValueSource(ints = {0, -1, 6, 99, Integer.MAX_VALUE, Integer.MIN_VALUE})
        @DisplayName("评分越界应被拒绝（400），且不得写库")
        void shouldRejectOutOfRangeRating(int rating) {
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.DISPOSING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            assertThatThrownBy(() -> disposalService.completeOrder(orderId, producerId, rating, "评价"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("评分需在 1 到 5 之间")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(400);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        @ParameterizedTest
        @ValueSource(ints = {1, 2, 3, 4, 5})
        @DisplayName("1~5 的评分应被接受")
        void shouldAcceptValidRating(int rating) {
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.DISPOSING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);
            when(wasteInfoMapper.selectById(10L)).thenReturn(new WasteInfo());

            disposalService.completeOrder(orderId, producerId, rating, "评价");

            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            assertThat(captor.getValue().getRating()).isEqualTo(rating);
        }

        @Test
        @DisplayName("rating 为 null 表示不评分，应被接受（该参数是可选的）")
        void shouldAcceptNullRating() {
            Long orderId = 1L;
            Long producerId = 5L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setProducerId(producerId);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.DISPOSING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);
            when(wasteInfoMapper.selectById(10L)).thenReturn(new WasteInfo());

            disposalService.completeOrder(orderId, producerId, null, null);

            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            assertThat(captor.getValue().getRating()).isNull();
        }
    }

    // ==================== 取消订单测试 ====================

    @Nested
    @DisplayName("取消订单 - cancelOrder")
    class CancelOrderTests {

        @Test
        @DisplayName("应该成功取消待确认状态的订单并恢复固废状态")
        void shouldCancelPendingOrderAndRestoreWaste() {
            // Given
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setWasteId(10L);
            order.setDisposerId(50L);
            order.setStatus(OrderStatusEnum.PENDING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);
            // 归属校验：当前登录用户(100L)绑定处置企业50
            DisposerEnterprise me = new DisposerEnterprise();
            me.setId(50L);
            me.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(me);

            WasteInfo waste = new WasteInfo();
            waste.setId(10L);
            waste.setStatus(2);
            when(wasteInfoMapper.selectById(10L)).thenReturn(waste);
            when(wasteInfoMapper.updateById(any(WasteInfo.class))).thenReturn(1);

            // When
            disposalService.cancelOrder(orderId, userId);

            // Then：订单状态应为已取消
            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(OrderStatusEnum.CANCELLED.getCode());

            // 固废状态应恢复为待处置
            ArgumentCaptor<WasteInfo> wasteCaptor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(wasteCaptor.capture());
            assertThat(wasteCaptor.getValue().getStatus()).isEqualTo(1);
        }

        @Test
        @DisplayName("非待确认状态的订单取消时应抛出BusinessException")
        void shouldThrowExceptionWhenCancelNonPendingOrder() {
            // Given
            Long orderId = 1L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setStatus(OrderStatusEnum.COMPLETED.getCode()); // 已完成

            when(orderMapper.selectById(orderId)).thenReturn(order);
            DisposerEnterprise me = new DisposerEnterprise();
            me.setId(50L);
            me.setUserId(100L);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(me);

            // When & Then：状态机统一校验，提示里带上当前状态与目标状态
            assertThatThrownBy(() -> disposalService.cancelOrder(orderId, 100L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不能变更为「已取消」")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(409);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("越权取消：非本企业的订单应被拒绝（403）")
        void shouldRejectCancelWhenNotOwner() {
            // Given：订单属于处置企业50，当前登录用户绑定企业99
            Long orderId = 1L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setStatus(OrderStatusEnum.PENDING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            DisposerEnterprise other = new DisposerEnterprise();
            other.setId(99L);
            other.setUserId(100L);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(other);

            // When & Then
            assertThatThrownBy(() -> disposalService.cancelOrder(orderId, 100L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权操作此订单")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }
    }

    // ==================== 更新处置进度测试 ====================

    @Nested
    @DisplayName("更新处置进度 - updateProgress")
    class UpdateProgressTests {

        @Test
        @DisplayName("处置企业应该能更新自己订单的处置进度")
        void shouldUpdateProgressForOwnOrder() {
            // Given
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.CONFIRMED.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            // When：更新为运输中
            disposalService.updateProgress(orderId, OrderStatusEnum.SHIPPING.getCode(), userId);

            // Then
            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(OrderStatusEnum.SHIPPING.getCode());
        }

        @Test
        @DisplayName("无权操作非本企业订单时应抛出BusinessException")
        void shouldThrowExceptionWhenNotOwnedByDisposer() {
            // Given
            Long orderId = 1L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);

            when(orderMapper.selectById(orderId)).thenReturn(order);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(99L); // 不同的处置企业
            disposer.setUserId(200L);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            // When & Then
            assertThatThrownBy(() ->
                    disposalService.updateProgress(orderId, OrderStatusEnum.SHIPPING.getCode(), 200L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权操作此订单");
        }

        @Test
        @DisplayName("状态更新为已完成时应同步更新固废状态为已处置")
        void shouldUpdateWasteStatusWhenCompleted() {
            // Given
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setWasteId(10L);
            order.setStatus(OrderStatusEnum.DISPOSING.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            WasteInfo waste = new WasteInfo();
            waste.setId(10L);
            when(wasteInfoMapper.selectById(10L)).thenReturn(waste);
            when(wasteInfoMapper.updateById(any(WasteInfo.class))).thenReturn(1);

            // When
            disposalService.updateProgress(orderId, OrderStatusEnum.COMPLETED.getCode(), userId);

            // Then：固废状态应为已处置(3)
            ArgumentCaptor<WasteInfo> wasteCaptor = ArgumentCaptor.forClass(WasteInfo.class);
            verify(wasteInfoMapper).updateById(wasteCaptor.capture());
            assertThat(wasteCaptor.getValue().getStatus()).isEqualTo(3);
        }

        /**
         * 以下用例锁住「处置方不能跳级/回退/写入非法状态码」。
         * <p>
         * 修复前 updateProgress 只校验归属，注释里写明「约定由前端按 2→3→4→5 提交，
         * 服务端不做兜底」—— 任意状态码都会被直接落库。
         * <p>
         * 反事实：去掉 {@code assertTransitionAllowed} 调用 → 这组用例全部失败。
         */
        @ParameterizedTest
        @CsvSource({
                "1, 3",   // 待确认 → 运输中（跳过了「已确认」）
                "1, 5",   // 待确认 → 已完成（跳两级）
                "2, 4",   // 已确认 → 处置中（跳过「运输中」）
                "2, 5",   // 已确认 → 已完成
                "3, 5",   // 运输中 → 已完成（跳过「处置中」）
                "5, 2",   // 已完成 → 已确认（状态回退）
                "5, 1",   // 已完成 → 待确认（状态回退）
                "6, 2",   // 已取消 → 已确认（复活已取消订单）
                "4, 3",   // 处置中 → 运输中（状态回退）
        })
        @DisplayName("非法状态迁移（跳级/回退/复活）应被拒绝（409），且不得写库")
        void shouldRejectIllegalTransition(int fromCode, int toCode) {
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setWasteId(10L);
            order.setStatus(fromCode);

            when(orderMapper.selectById(orderId)).thenReturn(order);
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            assertThatThrownBy(() -> disposalService.updateProgress(orderId, toCode, userId))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(409);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
            // 状态非法时更不能联动改固废状态
            verify(wasteInfoMapper, never()).updateById(any(WasteInfo.class));
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 7, 99, -1})
        @DisplayName("不存在的状态码应被拒绝（400，属参数错误而非状态冲突）")
        void shouldRejectUnknownStatusCode(int statusCode) {
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setStatus(OrderStatusEnum.CONFIRMED.getCode());

            when(orderMapper.selectById(orderId)).thenReturn(order);
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            assertThatThrownBy(() -> disposalService.updateProgress(orderId, statusCode, userId))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("订单状态不合法")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(400);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        @Test
        @DisplayName("库里存着枚举外的脏状态时不得继续写入（否则会制造更脏的数据）")
        void shouldRejectOrderWithCorruptedStatus() {
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setStatus(99);   // 历史脏数据

            when(orderMapper.selectById(orderId)).thenReturn(order);
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);

            assertThatThrownBy(() ->
                    disposalService.updateProgress(orderId, OrderStatusEnum.SHIPPING.getCode(), userId))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("订单当前状态异常")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(409);

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        @ParameterizedTest
        @CsvSource({"2, 3", "3, 4", "4, 5"})
        @DisplayName("合法逐级迁移应被放行")
        void shouldAllowLegalForwardTransition(int fromCode, int toCode) {
            Long orderId = 1L;
            Long userId = 100L;
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setDisposerId(50L);
            order.setWasteId(10L);
            order.setStatus(fromCode);

            when(orderMapper.selectById(orderId)).thenReturn(order);
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setUserId(userId);
            when(disposerMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(disposer);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);
            // 只有迁移到「已完成」时才会联动查固废，其余目标状态用不到它 —— 标 lenient 避免严格模式报错
            lenient().when(wasteInfoMapper.selectById(10L)).thenReturn(new WasteInfo());

            disposalService.updateProgress(orderId, toCode, userId);

            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(toCode);
        }
    }
}
