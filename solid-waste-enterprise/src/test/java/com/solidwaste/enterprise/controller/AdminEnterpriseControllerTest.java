package com.solidwaste.enterprise.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.GlobalExceptionHandler;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.mapper.EnterpriseAdminMapper;
import com.solidwaste.enterprise.service.DisposerEnterpriseService;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
 *   <li>审核通过 / 驳回（按「类型 + ID」精准定位）</li>
 *   <li><b>id 冲突场景</b>：处置企业与产生企业主键相同，审核不得串表</li>
 *   <li>非法类型、旧路径（无 type）等防御性场景</li>
 * </ul>
 * <p>
 * 使用 MockMvc 独立模式测试，不加载完整的 Spring 上下文。
 * 由于审核接口会抛 {@code BusinessException} 表达"类型非法"，
 * 这里显式注册 {@link GlobalExceptionHandler} 以便断言业务错误码。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AdminEnterpriseController 接口测试")
class AdminEnterpriseControllerTest {

    /** MockMvc 测试框架入口 */
    private MockMvc mockMvc;

    /** 产生企业服务（审核操作） */
    @Mock
    private ProducerEnterpriseService producerService;

    /** 处置企业服务（审核操作 + 清缓存） */
    @Mock
    private DisposerEnterpriseService disposerService;

    /** 管理端合并分页查询 Mapper（列表查询使用） */
    @Mock
    private EnterpriseAdminMapper enterpriseAdminMapper;

    /** 被测试的管理员企业审核控制器 */
    @InjectMocks
    private AdminEnterpriseController controller;

    /**
     * 初始化 MockMvc 独立模式
     * <p>
     * 注册全局异常处理器，使业务异常（类型非法 → 错误码 400）能以响应体形式被断言。
     */
    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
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
         * 测试：审核通过产生企业 —— 只应调用产生企业服务
         */
        @Test
        @DisplayName("审核通过-产生企业 - 只调用产生企业服务")
        void shouldApproveProducer() throws Exception {
            when(producerService.auditEnterprise(1L, AuditStatusEnum.APPROVED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/PRODUCER/1/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("已通过审核"));

            verify(producerService).auditEnterprise(1L, AuditStatusEnum.APPROVED);
            verifyNoInteractions(disposerService);
        }

        /**
         * 测试：审核通过处置企业 —— 只应调用处置企业服务
         */
        @Test
        @DisplayName("审核通过-处置企业 - 只调用处置企业服务")
        void shouldApproveDisposer() throws Exception {
            when(disposerService.auditEnterprise(3L, AuditStatusEnum.APPROVED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/DISPOSER/3/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("已通过审核"));

            verify(disposerService).auditEnterprise(3L, AuditStatusEnum.APPROVED);
            verifyNoInteractions(producerService);
        }

        /**
         * <b>核心回归用例</b>：两张表存在同 id 记录时，审核处置企业不得串到产生企业
         * <p>
         * 实测数据：产生企业 id 1..7、处置企业 id 1..6，<b>6/6 全部冲突</b>。
         * 修复前接口只接 id，内部先查产生企业表、命中即 return，
         * 于是对处置企业 id=3 点「通过」会把<b>产生企业 id=3</b> 置为已通过。
         * <p>
         * 本用例断言：审核 DISPOSER/3 时，产生企业服务<b>完全不被触碰</b>
         * （不是"结果碰巧对"，而是结构上不可能再去查产生企业表）。
         */
        @Test
        @DisplayName("id冲突回归 - 审核 DISPOSER/3 绝不触碰产生企业（同 id 也在）")
        void shouldNeverTouchProducerWhenAuditingCollidingDisposerId() throws Exception {
            // id=3 在两张表里都存在：处置企业服务返回成功
            when(disposerService.auditEnterprise(3L, AuditStatusEnum.APPROVED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/DISPOSER/3/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("已通过审核"));

            verify(disposerService).auditEnterprise(3L, AuditStatusEnum.APPROVED);
            // 关键断言：产生企业服务一次都不能被调用
            verifyNoInteractions(producerService);
        }

        /**
         * 测试：审核驳回处置企业时同样按类型定向，且 reason 参数被接受
         */
        @Test
        @DisplayName("审核驳回-处置企业 - 只调用处置企业服务")
        void shouldRejectDisposer() throws Exception {
            when(disposerService.auditEnterprise(3L, AuditStatusEnum.REJECTED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/DISPOSER/3/reject")
                            .param("reason", "资质不符合要求"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("已驳回"));

            verify(disposerService).auditEnterprise(3L, AuditStatusEnum.REJECTED);
            verifyNoInteractions(producerService);
        }

        /**
         * 测试：审核驳回产生企业
         */
        @Test
        @DisplayName("审核驳回-产生企业 - 只调用产生企业服务")
        void shouldRejectProducer() throws Exception {
            when(producerService.auditEnterprise(1L, AuditStatusEnum.REJECTED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/PRODUCER/1/reject")
                            .param("reason", "企业信息不完整"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("已驳回"));

            verify(producerService).auditEnterprise(1L, AuditStatusEnum.REJECTED);
            verifyNoInteractions(disposerService);
        }

        /**
         * 测试：目标类型下企业不存在 —— 保持既有契约（HTTP 200 + message=企业不存在）
         */
        @Test
        @DisplayName("企业不存在 - 返回 200 且 message 为「企业不存在」")
        void shouldReportNotFoundViaMessage() throws Exception {
            when(disposerService.auditEnterprise(999L, AuditStatusEnum.APPROVED)).thenReturn(false);

            mockMvc.perform(put("/api/admin/enterprise/DISPOSER/999/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.message").value("企业不存在"));
        }

        /**
         * 测试：类型大小写不敏感（与注册接口归一化 role 的风格保持一致）
         */
        @Test
        @DisplayName("类型归一化 - 小写 disposer 也能正确路由")
        void shouldNormalizeTypeCase() throws Exception {
            when(disposerService.auditEnterprise(3L, AuditStatusEnum.APPROVED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/disposer/3/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            verify(disposerService).auditEnterprise(3L, AuditStatusEnum.APPROVED);
        }

        /**
         * 测试：类型首尾空格被裁剪
         */
        @Test
        @DisplayName("类型归一化 - 首尾空格会被裁剪")
        void shouldTrimTypeWhitespace() throws Exception {
            when(producerService.auditEnterprise(1L, AuditStatusEnum.APPROVED)).thenReturn(true);

            mockMvc.perform(put("/api/admin/enterprise/{type}/{id}/approve", " PRODUCER ", 1L))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            verify(producerService).auditEnterprise(1L, AuditStatusEnum.APPROVED);
        }

        /**
         * 测试：未知类型必须报 400，<b>不能兜底成处置企业</b>
         * <p>
         * 一旦兜底，传错类型就会静默审错表 —— 正是本次修复要根除的行为。
         */
        @Test
        @DisplayName("非法类型 - 返回业务错误码400，且不触碰任何服务")
        void shouldRejectUnknownType() throws Exception {
            mockMvc.perform(put("/api/admin/enterprise/WAREHOUSE/1/approve"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(400));

            verifyNoInteractions(producerService, disposerService);
        }

        /**
         * 测试：旧的两段式路径不再进入审核逻辑
         * <p>
         * 这是"结构性保证"：旧客户端不会退化成"按 id 盲探"的误审行为。
         * <p>
         * 注意：这里<b>刻意不断言具体状态码</b>。独立 MockMvc 下"未匹配到处理器"的异常映射
         * 与真实应用（还隔着 Security 过滤器链）并不一致，断言状态码等于在测框架配置。
         * 真正要锁住的性质是：<b>请求没有到达任何一个审核逻辑</b>，
         * 因此只断言"不是成功响应" + "两个服务都没被触碰"。
         */
        @Test
        @DisplayName("旧路径 - 不带 type 的 /{id}/approve 不再进入审核逻辑")
        void shouldNotMapLegacyPathWithoutType() throws Exception {
            MvcResult result = mockMvc.perform(put("/api/admin/enterprise/1/approve"))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isNotEqualTo(200);
            verifyNoInteractions(producerService, disposerService);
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
}
