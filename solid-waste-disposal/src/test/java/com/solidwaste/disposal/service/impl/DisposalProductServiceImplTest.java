package com.solidwaste.disposal.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.disposal.dto.DisposalProductDTO;
import com.solidwaste.disposal.entity.DisposalProduct;
import com.solidwaste.disposal.mapper.DisposalProductMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * DisposalProductServiceImpl 单元测试
 * <p>
 * 测试再生产品服务实现类的增删改查逻辑。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("再生产品服务实现 - 单元测试")
class DisposalProductServiceImplTest {

    @Mock
    private DisposalProductMapper productMapper;

    @Mock
    private DisposerEnterpriseMapper disposerEnterpriseMapper;

    @InjectMocks
    private DisposalProductServiceImpl productService;

    /** 测试用的「当前登录用户ID」（处置企业用户） */
    private static final Long DISPOSER_USER_ID = 6L;

    /** 构造处置企业实体（仅设置归属校验所需字段） */
    private static DisposerEnterprise buildDisposerEnterprise(Long enterpriseId, Long userId) {
        DisposerEnterprise enterprise = new DisposerEnterprise();
        enterprise.setId(enterpriseId);
        enterprise.setUserId(userId);
        return enterprise;
    }

    // ==================== 查询产品列表测试 ====================

    @Nested
    @DisplayName("查询产品列表 - listByDisposer")
    class ListByDisposerTests {

        @Test
        @DisplayName("应该返回处置企业的上架产品列表")
        void shouldReturnActiveProducts() {
            // Given
            Long disposerId = 1L;
            DisposalProduct product1 = new DisposalProduct();
            product1.setId(1L);
            product1.setProductName("再生骨料");

            DisposalProduct product2 = new DisposalProduct();
            product2.setId(2L);
            product2.setProductName("再生砖");

            when(productMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(product1, product2));

            // When
            List<DisposalProduct> result = productService.listByDisposer(disposerId);

            // Then
            assertThat(result).hasSize(2);
            assertThat(result.get(0).getProductName()).isEqualTo("再生骨料");
            assertThat(result.get(1).getProductName()).isEqualTo("再生砖");
        }

        @Test
        @DisplayName("当企业没有上架产品时应返回空列表")
        void shouldReturnEmptyListWhenNoProducts() {
            // Given
            Long disposerId = 99L;
            when(productMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of());

            // When
            List<DisposalProduct> result = productService.listByDisposer(disposerId);

            // Then
            assertThat(result).isEmpty();
        }
    }

    // ==================== 新增产品测试 ====================

    @Nested
    @DisplayName("新增产品 - add")
    class AddTests {

        @Test
        @DisplayName("应该成功新增产品并设置上架状态")
        void shouldAddProductSuccessfully() {
            // Given
            Long disposerId = 1L;
            DisposalProductDTO dto = new DisposalProductDTO();
            dto.setProductName("再生骨料");
            dto.setProductDesc("建筑垃圾加工而成的再生骨料");
            dto.setSourceWaste("建筑渣土");

            when(productMapper.insert(any(DisposalProduct.class))).thenReturn(1);

            // When
            productService.add(disposerId, dto);

            // Then：验证插入数据正确
            ArgumentCaptor<DisposalProduct> captor = ArgumentCaptor.forClass(DisposalProduct.class);
            verify(productMapper).insert(captor.capture());
            DisposalProduct saved = captor.getValue();

            assertThat(saved.getDisposerId()).isEqualTo(disposerId);
            assertThat(saved.getProductName()).isEqualTo("再生骨料");
            assertThat(saved.getProductDesc()).isEqualTo("建筑垃圾加工而成的再生骨料");
            assertThat(saved.getSourceWaste()).isEqualTo("建筑渣土");
            assertThat(saved.getStatus()).isEqualTo(1); // 默认上架
        }

        @Test
        @DisplayName("新增产品默认状态应为上架(1)")
        void shouldSetDefaultStatusToActive() {
            // Given
            DisposalProductDTO dto = new DisposalProductDTO();
            dto.setProductName("测试产品");

            when(productMapper.insert(any(DisposalProduct.class))).thenReturn(1);

            // When
            productService.add(1L, dto);

            // Then
            ArgumentCaptor<DisposalProduct> captor = ArgumentCaptor.forClass(DisposalProduct.class);
            verify(productMapper).insert(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(1);
        }
    }

    // ==================== 修改产品测试 ====================

    @Nested
    @DisplayName("修改产品 - update")
    class UpdateTests {

        @Test
        @DisplayName("应该成功修改已存在的产品")
        void shouldUpdateProductSuccessfully() {
            // Given
            Long productId = 1L;
            DisposalProduct existing = new DisposalProduct();
            existing.setId(productId);
            existing.setDisposerId(10L);
            existing.setProductName("旧名称");

            when(productMapper.selectById(productId)).thenReturn(existing);
            when(productMapper.updateById(any(DisposalProduct.class))).thenReturn(1);
            // 归属校验：当前登录用户绑定企业10，与产品的 disposerId 一致
            when(disposerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildDisposerEnterprise(10L, DISPOSER_USER_ID));

            DisposalProductDTO dto = new DisposalProductDTO();
            dto.setProductName("新名称");
            dto.setProductDesc("新描述");

            // When
            productService.update(productId, DISPOSER_USER_ID, dto);

            // Then
            ArgumentCaptor<DisposalProduct> captor = ArgumentCaptor.forClass(DisposalProduct.class);
            verify(productMapper).updateById(captor.capture());
            assertThat(captor.getValue().getProductName()).isEqualTo("新名称");
            assertThat(captor.getValue().getProductDesc()).isEqualTo("新描述");
        }

        @Test
        @DisplayName("修改不存在的产品时应抛出BusinessException")
        void shouldThrowExceptionWhenProductNotFound() {
            // Given
            Long productId = 999L;
            when(productMapper.selectById(productId)).thenReturn(null);

            DisposalProductDTO dto = new DisposalProductDTO();
            dto.setProductName("不存在");

            // When & Then
            assertThatThrownBy(() -> productService.update(productId, DISPOSER_USER_ID, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("产品不存在");

            verify(productMapper, never()).updateById(any(DisposalProduct.class));
        }

        @Test
        @DisplayName("越权修改：非本企业的产品应被拒绝（403）")
        void shouldRejectUpdateWhenNotOwner() {
            // Given：产品属于企业10，当前登录用户绑定企业99
            Long productId = 1L;
            DisposalProduct othersProduct = new DisposalProduct();
            othersProduct.setId(productId);
            othersProduct.setDisposerId(10L);

            when(productMapper.selectById(productId)).thenReturn(othersProduct);
            when(disposerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildDisposerEnterprise(99L, DISPOSER_USER_ID));

            DisposalProductDTO dto = new DisposalProductDTO();
            dto.setProductName("越权改名");

            // When & Then
            assertThatThrownBy(() -> productService.update(productId, DISPOSER_USER_ID, dto))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("无权操作此产品")
                    .extracting(e -> ((BusinessException) e).getCode())
                    .isEqualTo(403);
            verify(productMapper, never()).updateById(any(DisposalProduct.class));
        }
    }

    // ==================== 删除产品测试 ====================

    @Nested
    @DisplayName("删除产品 - delete")
    class DeleteTests {

        @Test
        @DisplayName("应该软删除产品，状态设为下架")
        void shouldSoftDeleteProduct() {
            // Given
            Long productId = 1L;
            DisposalProduct product = new DisposalProduct();
            product.setId(productId);
            product.setDisposerId(10L);
            product.setStatus(1); // 上架中

            when(productMapper.selectById(productId)).thenReturn(product);
            when(productMapper.updateById(any(DisposalProduct.class))).thenReturn(1);
            when(disposerEnterpriseMapper.selectOne(any(LambdaQueryWrapper.class)))
                    .thenReturn(buildDisposerEnterprise(10L, DISPOSER_USER_ID));

            // When
            productService.delete(productId, DISPOSER_USER_ID);

            // Then：状态应为下架(0)
            ArgumentCaptor<DisposalProduct> captor = ArgumentCaptor.forClass(DisposalProduct.class);
            verify(productMapper).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(0);
        }

        @Test
        @DisplayName("删除不存在的产品时应抛出BusinessException")
        void shouldThrowExceptionWhenDeleteNonExistentProduct() {
            // Given
            Long productId = 999L;
            when(productMapper.selectById(productId)).thenReturn(null);

            // When & Then
            assertThatThrownBy(() -> productService.delete(productId, DISPOSER_USER_ID))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("产品不存在");

            verify(productMapper, never()).updateById(any(DisposalProduct.class));
        }
    }
}
