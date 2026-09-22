package com.solidwaste.enterprise.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.EnterpriseAdminMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * AdminEnterpriseController 单元测试
 * <p>
 * 测试管理员企业审核接口：
 * <ul>
 *   <li>企业列表查询（合并产生/处置企业，支持状态筛选与分页）</li>
 *   <li>审核通过（产生企业和处置企业）</li>
 *   <li>审核驳回（产生企业和处置企业）</li>
 *   <li>企业不存在的边界场景</li>
 * </ul>
 * <p>
 * 使用 MockMvc 独立模式测试，不加载完整的 Spring 上下文。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AdminEnterpriseController 接口测试")
class AdminEnterpriseControllerTest {

    /** MockMvc 测试框架入口 */
    private MockMvc mockMvc;

    /** 产生企业 Mapper */
    @Mock
    private ProducerEnterpriseMapper producerMapper;

    /** 处置企业 Mapper */
    @Mock
    private DisposerEnterpriseMapper disposerMapper;

    /** 管理端合并分页查询 Mapper（P1-4 起列表查询走此 Mapper） */
    @Mock
    private EnterpriseAdminMapper enterpriseAdminMapper;

    /** 被测试的管理员企业审核控制器 */
    @InjectMocks
    private AdminEnterpriseController controller;

    /**
     * 初始化 MockMvc 独立模式
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Nested
    @DisplayName("企业列表查询")
    class ListEnterprises {

        /**
         * 测试：查询全部企业列表
         * 验证结果来自合并分页 Mapper（P1-4：已由内存分页改为 SQL 分页）
         */
        @Test
        @DisplayName("全量列表 - 通过 UNION 分页查询返回合并结果")
        void shouldListAllEnterprises() throws Exception {
            when(enterpriseAdminMapper.selectMergedEnterprisePage(any(), any()))
                    .thenReturn(buildPage(List.of(buildProducerRow()), 1));

            mockMvc.perform(get("/api/admin/enterprise/list")
                            .param("page", "1")
                            .param("size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.records[0].name").value("北京化工有限公司"))
                    .andExpect(jsonPath("$.data.records[0].type").value("PRODUCER"));
        }

        /**
         * 测试：按审核状态筛选
         * 验证 auditStatus 被原样传递给 Mapper —— 筛选应下沉到 SQL，而不是在应用侧过滤
         */
        @Test
        @DisplayName("状态筛选 - auditStatus 传递给 Mapper 并返回筛选结果")
        void shouldFilterByAuditStatus() throws Exception {
            when(enterpriseAdminMapper.selectMergedEnterprisePage(any(), eq(0)))
                    .thenReturn(buildPage(List.of(buildProducerRow()), 1));

            mockMvc.perform(get("/api/admin/enterprise/list")
                            .param("auditStatus", "0")
                            .param("page", "1")
                            .param("size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.records[0].auditStatus").value(0));

            verify(enterpriseAdminMapper).selectMergedEnterprisePage(any(), eq(0));
        }

        /**
         * 测试：混合企业列表（产生 + 处置）
         * 验证两类企业的行结构都能正确透传（排序已在 SQL 层完成）
         */
        @Test
        @DisplayName("混合列表 - 产生企业与处置企业行均正确返回")
        void shouldMergeBothEnterpriseTypes() throws Exception {
            when(enterpriseAdminMapper.selectMergedEnterprisePage(any(), any()))
                    .thenReturn(buildPage(List.of(buildDisposerRow(), buildProducerRow()), 2));

            mockMvc.perform(get("/api/admin/enterprise/list")
                            .param("page", "1")
                            .param("size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.total").value(2))
                    .andExpect(jsonPath("$.data.records[0].type").value("DISPOSER"))
                    .andExpect(jsonPath("$.data.records[1].type").value("PRODUCER"));
        }
    }

    @Nested
    @DisplayName("企业审核操作")
    class AuditOperations {

        /**
         * 测试：审核通过 - 产生企业
         * 验证产生企业审核通过后状态变为已通过
         */
        @Test
        @DisplayName("审核通过-产生企业 - 状态设为已通过")
        void shouldApproveProducer() throws Exception {
            ProducerEnterprise producer = buildProducerEnterprise();
            producer.setAuditStatus(0);  // 初始：待审核

            when(producerMapper.selectById(1L)).thenReturn(producer);

            mockMvc.perform(put("/api/admin/enterprise/1/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // 验证审核状态已更新为"已通过"
            verify(producerMapper, times(1)).updateById(argThat((ProducerEnterprise entity) ->
                    entity.getAuditStatus() == 1
            ));
        }

        /**
         * 测试：审核通过 - 处置企业
         * 验证处置企业审核通过后状态变为已通过
         */
        @Test
        @DisplayName("审核通过-处置企业 - 产生企业不存在时匹配处置企业")
        void shouldApproveDisposerWhenProducerNotFound() throws Exception {
            // Mock：产生企业不存在
            when(producerMapper.selectById(100L)).thenReturn(null);
            // Mock：处置企业存在
            DisposerEnterprise disposer = buildDisposerEnterprise();
            disposer.setAuditStatus(0);
            when(disposerMapper.selectById(100L)).thenReturn(disposer);

            mockMvc.perform(put("/api/admin/enterprise/100/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // 验证处置企业审核状态已更新
            verify(disposerMapper, times(1)).updateById(argThat((DisposerEnterprise entity) ->
                    entity.getAuditStatus() == 1
            ));
        }

        /**
         * 测试：审核驳回 - 产生企业
         */
        @Test
        @DisplayName("审核驳回-产生企业 - 状态设为已驳回")
        void shouldRejectProducer() throws Exception {
            ProducerEnterprise producer = buildProducerEnterprise();
            producer.setAuditStatus(0);  // 初始：待审核

            when(producerMapper.selectById(1L)).thenReturn(producer);

            mockMvc.perform(put("/api/admin/enterprise/1/reject")
                            .param("reason", "企业信息不完整"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // 验证审核状态已更新为"已驳回"
            verify(producerMapper, times(1)).updateById(argThat((ProducerEnterprise entity) ->
                    entity.getAuditStatus() == 2
            ));
        }

        /**
         * 测试：审核驳回 - 处置企业
         */
        @Test
        @DisplayName("审核驳回-处置企业 - 产生企业不存在时匹配处置企业")
        void shouldRejectDisposerWhenProducerNotFound() throws Exception {
            when(producerMapper.selectById(200L)).thenReturn(null);
            DisposerEnterprise disposer = buildDisposerEnterprise();
            disposer.setAuditStatus(0);
            when(disposerMapper.selectById(200L)).thenReturn(disposer);

            mockMvc.perform(put("/api/admin/enterprise/200/reject")
                            .param("reason", "资质不符合要求"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            verify(disposerMapper, times(1)).updateById(argThat((DisposerEnterprise entity) ->
                    entity.getAuditStatus() == 2
            ));
        }

        /**
         * 测试：审核操作 - 企业不存在
         * 验证两种类型都未匹配到时仍返回成功（不抛异常）
         */
        @Test
        @DisplayName("企业不存在 - 两种类型都未匹配到")
        void shouldReturnNotFoundWhenNeitherExists() throws Exception {
            when(producerMapper.selectById(999L)).thenReturn(null);
            when(disposerMapper.selectById(999L)).thenReturn(null);

            mockMvc.perform(put("/api/admin/enterprise/999/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // 验证没有执行任何更新操作
            verify(producerMapper, never()).updateById(any(ProducerEnterprise.class));
            verify(disposerMapper, never()).updateById(any(DisposerEnterprise.class));
        }
    }

    @Nested
    @DisplayName("分页功能")
    class Pagination {

        /**
         * 测试：分页参数正确透传
         * 验证页码与每页条数被放入分页对象（实际切页由数据库完成）
         */
        @Test
        @DisplayName("分页 - 页码与每页条数正确传入 Mapper")
        void shouldPaginateCorrectly() throws Exception {
            when(enterpriseAdminMapper.selectMergedEnterprisePage(any(), any()))
                    .thenReturn(buildPage(List.of(buildProducerRow()), 3));

            mockMvc.perform(get("/api/admin/enterprise/list")
                            .param("page", "2")
                            .param("size", "2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.total").value(3))
                    .andExpect(jsonPath("$.data.page").value(2))
                    .andExpect(jsonPath("$.data.size").value(2));

            // 页码 / 条数应体现在传给 Mapper 的分页对象上，而不是在应用侧切页
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Page<Map<String, Object>>> captor = ArgumentCaptor.forClass(Page.class);
            verify(enterpriseAdminMapper).selectMergedEnterprisePage(captor.capture(), any());
            assertThat(captor.getValue().getCurrent()).isEqualTo(2);
            assertThat(captor.getValue().getSize()).isEqualTo(2);
        }

        /**
         * 测试：size 超过上限时被截断（P1-5 回归）
         */
        @Test
        @DisplayName("分页 - size 超过上限被截断为 100")
        void shouldClampOversizedPageSize() throws Exception {
            when(enterpriseAdminMapper.selectMergedEnterprisePage(any(), any()))
                    .thenReturn(buildPage(List.of(), 0));

            mockMvc.perform(get("/api/admin/enterprise/list")
                            .param("page", "1")
                            .param("size", "100000"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.size").value(100));
        }
    }

    // ==================== 辅助方法 ====================

    /**
     * 构建模拟 UNION 分页查询返回的一行「产生企业」数据
     * （key 与 EnterpriseAdminMapper 中 SQL 的列别名保持一致）
     */
    private Map<String, Object> buildProducerRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 1L);
        row.put("name", "北京化工有限公司");
        row.put("type", "PRODUCER");
        row.put("creditCode", "91110000MA12345678");
        row.put("city", "北京市");
        row.put("industryType", "化工");
        row.put("disposalMethod", null);
        row.put("annualCapacity", null);
        row.put("contactPerson", "张三");
        row.put("contactPhone", "13800138000");
        row.put("address", "北京市朝阳区XX路100号");
        row.put("auditStatus", 0);
        row.put("registerTime", LocalDateTime.of(2025, 1, 1, 10, 0));
        return row;
    }

    /**
     * 构建模拟 UNION 分页查询返回的一行「处置企业」数据
     */
    private Map<String, Object> buildDisposerRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 2L);
        row.put("name", "北京绿源环保处置有限公司");
        row.put("type", "DISPOSER");
        row.put("creditCode", "91110000MA87654321");
        row.put("city", "北京市");
        row.put("industryType", null);
        row.put("disposalMethod", "1,2,3");
        row.put("annualCapacity", new BigDecimal("50000.00"));
        row.put("contactPerson", "李四");
        row.put("contactPhone", "13900139000");
        row.put("address", "北京市通州区XX路200号");
        row.put("auditStatus", 0);
        row.put("registerTime", LocalDateTime.of(2025, 6, 1, 10, 0));
        return row;
    }

    /**
     * 构建分页查询返回结果
     */
    private Page<Map<String, Object>> buildPage(List<Map<String, Object>> records, long total) {
        Page<Map<String, Object>> page = new Page<>(1, 10);
        page.setRecords(records);
        page.setTotal(total);
        return page;
    }

    /**
     * 构建测试用的产生企业实体
     */
    private ProducerEnterprise buildProducerEnterprise() {
        ProducerEnterprise p = new ProducerEnterprise();
        p.setId(1L);
        p.setEnterpriseName("北京化工有限公司");
        p.setCreditCode("91110000MA12345678");
        p.setCity("北京市");
        p.setIndustryType("化工");
        p.setContactPerson("张三");
        p.setContactPhone("13800138000");
        p.setAddress("北京市朝阳区XX路100号");
        p.setAuditStatus(1);
        p.setCreateTime(LocalDateTime.now());
        return p;
    }

    /**
     * 构建测试用的处置企业实体
     */
    private DisposerEnterprise buildDisposerEnterprise() {
        DisposerEnterprise d = new DisposerEnterprise();
        d.setId(2L);
        d.setEnterpriseName("北京绿源环保处置有限公司");
        d.setCreditCode("91110000MA87654321");
        d.setCity("北京市");
        d.setDisposalTypes("1,2,3");
        d.setDisposalCapacity(new BigDecimal("50000.00"));
        d.setContactPerson("李四");
        d.setContactPhone("13900139000");
        d.setAddress("北京市通州区XX路200号");
        d.setAuditStatus(1);
        d.setCreateTime(LocalDateTime.now());
        return d;
    }
}
