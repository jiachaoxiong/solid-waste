package com.solidwaste.enterprise.controller;

import com.solidwaste.common.BusinessException;
import com.solidwaste.common.GlobalExceptionHandler;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PublicEnterpriseController 单元测试 —— 锁住公开企业详情页的两条安全语义
 * <p>
 * 背景：这是<b>匿名可访问</b>的接口，修复前有两个问题：
 * <ol>
 *   <li><b>手机号原样返回</b> —— 脚本遍历 id 即可批量爬取全站企业联系方式；</li>
 *   <li><b>不校验审核状态</b> —— 待审核(0) 甚至已驳回(2) 的企业只要 id 存在就能被查到，
 *       等于把「企业入驻审核」的结论直接绕过，公开页面上会出现未经审核的企业资料。</li>
 * </ol>
 * <p>
 * 反事实验证：把 {@code DesensitizeUtil.maskPhone} 去掉 → 脱敏用例失败；
 * 把 {@code AuditStatusEnum.isApproved} 判断去掉 → 审核过滤用例失败。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("公开企业详情 PublicEnterpriseController")
class PublicEnterpriseControllerTest {

    private MockMvc mockMvc;

    @Mock
    private ProducerEnterpriseMapper producerEnterpriseMapper;

    @Mock
    private DisposerEnterpriseMapper disposerEnterpriseMapper;

    @InjectMocks
    private PublicEnterpriseController controller;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    /** 构造已通过审核的产生企业 */
    private ProducerEnterprise approvedProducer() {
        ProducerEnterprise e = new ProducerEnterprise();
        e.setId(1L);
        e.setEnterpriseName("北京建筑集团");
        e.setCreditCode("91110000100000000X");
        e.setIndustryType("建筑业");
        e.setProvince("北京市");
        e.setCity("北京市");
        e.setAddress("北京市朝阳区某路1号");
        e.setContactPerson("张三");
        e.setContactPhone("13800138000");
        e.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
        return e;
    }

    /** 构造已通过审核的处置企业 */
    private DisposerEnterprise approvedDisposer() {
        DisposerEnterprise e = new DisposerEnterprise();
        e.setId(1L);
        e.setEnterpriseName("北京环保科技公司");
        e.setCreditCode("91110000200000000Y");
        e.setProvince("北京市");
        e.setCity("北京市");
        e.setAddress("北京市海淀区某路2号");
        e.setContactPerson("李四");
        e.setContactPhone("13900139000");
        e.setDisposalTypes("[\"工业固废\",\"粉煤灰\"]");
        e.setDisposalCapacity(new java.math.BigDecimal("888.00"));
        e.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
        return e;
    }

    @Nested
    @DisplayName("联系方式脱敏")
    class PhoneMasking {

        @Test
        @DisplayName("产生企业：手机号必须掩码为「前 3 后 4」，不得返回完整号码")
        void producerPhoneMustBeMasked() throws Exception {
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(approvedProducer());

            mockMvc.perform(get("/api/public/enterprise/producer/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.contactPhone").value("138****8000"))
                    // 完整号码的任何片段都不得出现在响应里
                    .andExpect(jsonPath("$.data.contactPhone").value(
                            org.hamcrest.Matchers.not("13800138000")));
        }

        @Test
        @DisplayName("处置企业：手机号同样必须掩码")
        void disposerPhoneMustBeMasked() throws Exception {
            when(disposerEnterpriseMapper.selectById(1L)).thenReturn(approvedDisposer());

            mockMvc.perform(get("/api/public/enterprise/disposer/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.contactPhone").value("139****9000"));
        }

        @Test
        @DisplayName("企业未填手机号时必须原样返回 null（不得制造 *** 假数据）")
        void missingPhoneMustStayNull() throws Exception {
            ProducerEnterprise e = approvedProducer();
            e.setContactPhone(null);
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(e);

            mockMvc.perform(get("/api/public/enterprise/producer/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.contactPhone").doesNotExist());
        }
    }

    @Nested
    @DisplayName("审核状态过滤")
    class AuditStatusFilter {

        @ParameterizedTest
        @NullSource
        @ValueSource(ints = {0, 2, 99})
        @DisplayName("未通过审核（待审/驳回/脏值/null）的产生企业不得对外暴露")
        void unapprovedProducerMustNotBeExposed(Integer auditStatus) {
            ProducerEnterprise e = approvedProducer();
            e.setAuditStatus(auditStatus);
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(e);

            // 与「不存在」返回同一条提示，避免通过报错差异探测企业是否存在
            assertThatThrownBy(() -> controller.getEnterprise("producer", 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业不存在");
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(ints = {0, 2, 99})
        @DisplayName("未通过审核的处置企业不得对外暴露")
        void unapprovedDisposerMustNotBeExposed(Integer auditStatus) {
            DisposerEnterprise e = approvedDisposer();
            e.setAuditStatus(auditStatus);
            when(disposerEnterpriseMapper.selectById(1L)).thenReturn(e);

            assertThatThrownBy(() -> controller.getEnterprise("disposer", 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业不存在");
        }

        @Test
        @DisplayName("已通过审核的企业正常返回")
        void approvedEnterpriseMustBeReturned() throws Exception {
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(approvedProducer());

            mockMvc.perform(get("/api/public/enterprise/producer/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("北京建筑集团"))
                    .andExpect(jsonPath("$.data.type").value("PRODUCER"));
        }
    }

    @Nested
    @DisplayName("参数与类型校验（既有行为，不应被本次改动破坏）")
    class TypeValidation {

        @Test
        @DisplayName("type 只认小写 producer/disposer，其它取值一律拒绝")
        void typeMustBeLowerCase() {
            assertThatThrownBy(() -> controller.getEnterprise("PRODUCER", 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("不支持的企业类型");
        }

        @Test
        @DisplayName("企业不存在时抛业务异常")
        void missingEnterpriseMustThrow() {
            when(producerEnterpriseMapper.selectById(99L)).thenReturn(null);

            assertThatThrownBy(() -> controller.getEnterprise("producer", 99L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("企业不存在");
        }

        @Test
        @DisplayName("响应不得包含 licenseUrl 等内部字段（只暴露手工挑选的公开字段）")
        void internalFieldsMustNotLeak() throws Exception {
            ProducerEnterprise e = approvedProducer();
            e.setLicenseUrl("https://oss.example.com/license/secret.pdf");
            when(producerEnterpriseMapper.selectById(1L)).thenReturn(e);

            String body = mockMvc.perform(get("/api/public/enterprise/producer/1"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(body).doesNotContain("licenseUrl");
            assertThat(body).doesNotContain("secret.pdf");
            assertThat(body).doesNotContain("auditStatus");
        }
    }
}
