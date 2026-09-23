package com.solidwaste.statistics.controller;

import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import com.solidwaste.statistics.dto.ProducerOverviewVO;
import com.solidwaste.statistics.service.StatisticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * ProducerStatisticsController 接口测试
 * <p>
 * 重点验证两件事：
 * <ol>
 *   <li><b>统计范围由登录身份决定，客户端无法指定</b>：控制器必须把 JWT 里的 userId
 *       经企业服务换算成<b>企业ID</b> 后再交给统计服务；否则任何人换个参数就能
 *       窥探他人企业的固废与订单规模。</li>
 *   <li>响应结构与既有约定一致（统一 {@code Result} 包装、HTTP 恒 200）。</li>
 * </ol>
 * <p>
 * <b>注意</b>：独立 MockMvc 不加载 Spring 容器，因此类上的 {@code @PreAuthorize}
 * 不会被应用（方法级安全需要代理）。角色校验由 URL 级规则覆盖
 * （{@code /api/producer/**} → {@code hasRole("PRODUCER")}），不在本测试范围内。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("产生企业统计接口 - ProducerStatisticsController")
class ProducerStatisticsControllerTest {

    private MockMvc mockMvc;

    @Mock
    private StatisticsService statisticsService;

    @Mock
    private ProducerEnterpriseService producerEnterpriseService;

    @InjectMocks
    private ProducerStatisticsController controller;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    void tearDown() {
        // SecurityContextHolder 基于 ThreadLocal，测试之间必须清理，否则会串味
        SecurityContextHolder.clearContext();
    }

    /** 模拟已登录：过滤器写入的 principal 是 userId 的字符串形式 */
    private void loginAs(Long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(String.valueOf(userId), null,
                        List.of(new SimpleGrantedAuthority("ROLE_PRODUCER"))));
    }

    @Test
    @DisplayName("按登录身份统计 - userId 必须被换算成企业ID后再查询")
    void shouldResolveEnterpriseIdFromJwtIdentity() throws Exception {
        loginAs(53L);
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(18L);
        when(producerEnterpriseService.getCurrentEnterprise(53L)).thenReturn(enterprise);
        when(statisticsService.getProducerOverview(18L)).thenReturn(buildVo(0L, 0L));

        mockMvc.perform(get("/api/producer/statistics/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.myWasteCount").value(0))
                .andExpect(jsonPath("$.data.partnerDisposers").value(0));

        // 关键断言：交给统计服务的是【企业ID】18，而不是【用户ID】53
        verify(statisticsService).getProducerOverview(18L);
        verify(statisticsService, never()).getProducerOverview(53L);
    }

    @Test
    @DisplayName("正常返回 - 两个指标原样透传给前端")
    void shouldReturnMetrics() throws Exception {
        loginAs(53L);
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(18L);
        when(producerEnterpriseService.getCurrentEnterprise(53L)).thenReturn(enterprise);
        when(statisticsService.getProducerOverview(18L)).thenReturn(buildVo(7L, 3L));

        mockMvc.perform(get("/api/producer/statistics/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.myWasteCount").value(7))
                .andExpect(jsonPath("$.data.partnerDisposers").value(3));
    }

    @Test
    @DisplayName("不接受客户端指定企业 - 传了 producerId 参数也不会被使用")
    void shouldIgnoreClientSuppliedEnterpriseId() throws Exception {
        loginAs(53L);
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(18L);
        when(producerEnterpriseService.getCurrentEnterprise(53L)).thenReturn(enterprise);
        when(statisticsService.getProducerOverview(18L)).thenReturn(buildVo(1L, 1L));

        // 尝试用参数把统计范围指向别的企业（比如企业1）——应当被完全忽略
        mockMvc.perform(get("/api/producer/statistics/overview").param("producerId", "1"))
                .andExpect(status().isOk());

        verify(statisticsService).getProducerOverview(18L);
        verify(statisticsService, never()).getProducerOverview(1L);
    }

    private ProducerOverviewVO buildVo(Long myWasteCount, Long partnerDisposers) {
        ProducerOverviewVO vo = new ProducerOverviewVO();
        vo.setMyWasteCount(myWasteCount);
        vo.setPartnerDisposers(partnerDisposers);
        return vo;
    }
}
