package com.solidwaste.statistics.controller;

import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import com.solidwaste.statistics.dto.ProducerOverviewVO;
import com.solidwaste.statistics.service.StatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 产生企业端统计控制器 —— 工作台「我的」口径指标
 * <p>
 * <b>为什么单独建一个控制器，而不是往 {@link StatisticsController} 里加方法</b>：
 * {@code StatisticsController} 的四个接口都在 {@code /api/public/**} 白名单里、
 * <b>不校验 JWT</b>，因此方法体内拿不到当前登录用户 —— 该类的类注释里明确写了
 * 「切勿在此类中新增依赖登录态的接口（如"我的统计"），应另建受保护路径」。
 * 本类就是那条受保护路径。
 * <p>
 * <b>与公开统计接口的本质区别（口径）</b>：
 * <ul>
 *   <li>{@code /api/public/statistics/overview} —— <b>平台级</b>全表计数，回答"平台上总共有多少"，
 *       供官网首页、管理端看板使用，匿名可访问。</li>
 *   <li>本类的 {@code /api/producer/statistics/overview} —— <b>企业自身</b>口径，
 *       回答"我这个企业有多少"，必须登录且必须是产生企业角色。</li>
 * </ul>
 * 两者<b>不可互相替代</b>。历史上产生企业工作台误用了前者，导致一个从未发布过固废的
 * 新企业看到「我的固废 11 条」（那是全平台的累计发布数），点进「我的固废」列表却是空的。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li><b>企业ID 由 JWT 推导，不接受客户端传参</b>：入参是 JWT 里的 {@code userId}，
 *       必须经企业服务换算成<b>企业ID</b>（{@code t_waste_info.producer_id} 与
 *       {@code t_disposal_order.producer_id} 存的都是企业ID）。
 *       若允许客户端直接传企业ID，就能枚举他人的固废与订单规模。</li>
 *   <li><b>双层鉴权</b>：类级 {@code @PreAuthorize} 与 URL 级规则
 *       （{@code /api/producer/**} → {@code hasRole("PRODUCER")}）双重保障，
 *       避免路径重构后权限被静默降级。</li>
 *   <li><b>未完善企业信息会抛异常而不是返回 0</b>：{@code getCurrentEnterprise} 在用户
 *       还没填企业资料时抛业务异常（"企业信息未完善"）。这是有意的 —— 此时"我的固废为 0"
 *       会掩盖"你还没建企业档案"这个真正需要用户处理的问题。</li>
 *   <li><b>薄控制器</b>：不做业务加工、不捕获异常，直接把 Service 返回值交给 {@code Result.ok(...)}；
 *       HTTP 状态码恒为 200，前端必须判断响应体里的 {@code code}。</li>
 * </ul>
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/producer/statistics")
@PreAuthorize("hasRole('PRODUCER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class ProducerStatisticsController {

    /** 统计服务 —— 提供按企业过滤的概览指标 */
    private final StatisticsService statisticsService;
    /** 产生企业服务 —— 用于把 JWT 中的 userId 换算成企业ID */
    private final ProducerEnterpriseService producerEnterpriseService;

    /**
     * 获取当前产生企业自己的工作台概览
     * <p>
     * 返回 {@link ProducerOverviewVO}，包含「我的固废条数」与「合作处置企业数」两个指标，
     * 口径详见该 DTO 的注释。
     * <p>
     * <b>注意</b>：本接口无任何请求参数 —— 统计范围完全由登录身份决定，
     * 客户端无法指定统计哪个企业。
     * <p>
     * <b>注意</b>：新企业（没有固废、没有订单）返回的两个计数都是 {@code 0}，
     * 这是正常结果而不是错误。
     *
     * @return 企业自身口径的概览，统一响应体 {@code Result}；
     *         {@code data} 为 {@link ProducerOverviewVO}，字段全部有值，<b>不会为 null</b>
     * @throws com.solidwaste.common.BusinessException 未登录（401）或该账号尚未完善企业信息
     */
    @GetMapping("/overview")
    public Result<ProducerOverviewVO> overview() {
        return Result.ok(statisticsService.getProducerOverview(currentProducerEnterpriseId()));
    }

    /**
     * 把 JWT 中的用户身份换算为产生企业ID
     * <p>
     * 与 {@code WasteController#currentProducerEnterpriseId()} 保持同一套换算方式，
     * 避免两处口径不一致。
     * <p>
     * <b>注意</b>：本方法<b>不会返回 null</b> —— 未登录时 {@code CurrentUserUtil.getUserId()}
     * 直接抛 401；用户尚未完善企业信息时 {@code getCurrentEnterprise} 抛业务异常。
     * 两条失败路径都是异常而不是空值，因此调用方既不需要也无法做判空。
     * <p>
     * <b>注意</b>：入口是 {@code userId}、出口是<b>企业ID</b>，两者不可互换使用；
     * 每次调用会查一次企业表，同一请求内多处使用时建议提取为局部变量复用。
     *
     * @return 当前登录用户对应的产生企业ID
     * @throws com.solidwaste.common.BusinessException 未登录或登录态失效（401）
     * @throws com.solidwaste.common.BusinessException 该用户尚未完善企业信息
     */
    private Long currentProducerEnterpriseId() {
        return producerEnterpriseService.getCurrentEnterprise(CurrentUserUtil.getUserId()).getId();
    }
}
