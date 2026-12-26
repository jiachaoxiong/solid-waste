package com.solidwaste.statistics.controller;

import com.solidwaste.common.RateLimitExceededException;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.ClientIpResolver;
import com.solidwaste.common.util.RedisRateLimiter;
import com.solidwaste.statistics.dto.CityStatsVO;
import com.solidwaste.statistics.dto.OrderTrendVO;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 数据统计控制器
 * <p>
 * 提供平台的公开统计接口，包括：
 * <ul>
 *   <li>平台数据概览：企业总数、固废数量、处置量、资源化利用率</li>
 *   <li>京津冀区域统计：北京、天津、河北三地的固废数据对比</li>
 *   <li>固废分类统计：按固废分类维度的数量分布</li>
 *   <li>处置企业排名：按完成订单数和处置量排名</li>
 * </ul>
 * 所有接口均为公开接口，无需认证。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li><b>路径前缀 {@code /api/public/**}</b>：这四个接口位于安全白名单中，
 *       不校验 JWT，因此方法体内<b>拿不到当前登录用户</b>。
 *       切勿在此类中新增依赖登录态的接口（如"我的统计"），应另建受保护路径 ——
 *       产生企业端工作台的「我的」口径指标就放在
 *       {@link ProducerStatisticsController}（{@code /api/producer/statistics/**}）。</li>
 *   <li><b>统一包一层 {@link Result}</b>：响应体形如
 *       {@code {"code":200,"message":"操作成功","data":...}}，
 *       正常路径下 HTTP 状态码恒为 200，前端必须判断 {@code code} 而不是 HTTP 状态。</li>
 *   <li><b>薄控制器</b>：本类不做参数校验、不做业务加工、不做异常捕获，
 *       直接把 Service 的返回值交给 {@code Result.ok(...)}；
 *       四个接口<b>均无请求参数</b>（无分页、无筛选条件）。</li>
 *   <li><b>返回类型混合</b>：概览与区域统计是强类型 VO，
 *       分类统计与企业排名是 {@code List<Map<String, Object>>} 的弱类型结构，
 *       前端需按 Service 层约定的 key 取值。</li>
 * </ul>
 * <p>
 * <b>注意</b>：这四个接口每次调用都会触发全表扫描式的内存聚合（详见
 * {@code StatisticsServiceImpl}），属于「重查询」；
 * 看板轮询场景应在网关或前端加缓存，避免高频直连。
 * <p>
 * <b>注意</b>：依赖由 {@code @RequiredArgsConstructor} 注入的 {@code final} 字段完成，
 * 不要改成字段注入，否则会破坏构造器注入的不可变性。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class StatisticsController {

    private final StatisticsService statisticsService;

    /**
     * 基于 Redis 的固定窗口限流器 —— 计数跨实例共享
     */
    private final RedisRateLimiter rateLimiter;

    /**
     * 客户端 IP 解析器 —— 限流维度的可信来源（默认不信任客户端可控的代理头）
     */
    private final ClientIpResolver clientIpResolver;

    /**
     * 单 IP 每分钟允许的统计查询次数
     * <p>
     * 取 60 是「够数据大屏轮询 + 门户首页加载，又能把攻击者的重查询次数压到可承受范围」的折中：
     * 6 个接口各调一次是 6 次，大屏每 10 秒刷新一轮是 6 次/分，60 次/分留了 10 倍余量。
     * <p>
     * 注意阈值是<b>写死在代码里</b>的，调整需要重新编译 —— 与 {@code AiController} 的匿名限流一致。
     */
    private static final int STATS_IP_LIMIT = 60;

    /** 限流窗口 —— 固定窗口，存在临界突刺，用于防刷足够 */
    private static final Duration RATE_LIMIT_WINDOW = Duration.ofMinutes(1);

    /** 限流 key 前缀 —— 与 AI、认证的限流键空间隔离 */
    private static final String STATS_IP_KEY_PREFIX = "rate:stats:";

    /**
     * 按客户端 IP 执行固定窗口限流
     * <p>
     * 6 个统计接口<b>共用同一个计数器</b>（同一前缀），因此「6 个接口各刷一轮」
     * 不会得到 6 倍配额 —— 攻击者无法通过换接口绕过限制。
     * <p>
     * <b>可用性取舍</b>：{@link RedisRateLimiter} 在 Redis 故障时 fail-open 放行，
     * 因此本方法不能被当作「一定生效的防线」；配合 Service 层的缓存后，
     * 即使限流短暂失效，单次重查询的成本也已被缓存摊薄。
     *
     * @param request HTTP 请求，用于解析客户端 IP
     * @throws RateLimitExceededException 已超限时抛出，由全局处理器映射为 HTTP 429
     */
    private void enforceIpRateLimit(HttpServletRequest request) {
        String clientIp = clientIpResolver.resolve(request);
        if (rateLimiter.tryAcquire(STATS_IP_KEY_PREFIX + clientIp, STATS_IP_LIMIT, RATE_LIMIT_WINDOW) < 0) {
            // 提示刻意不含阈值与剩余时间，避免被用来探测限流策略
            throw new RateLimitExceededException("请求过于频繁，请稍后再试");
        }
    }

    /**
     * 获取平台数据概览
     * <p>
     * 包含累计企业数、固废发布总数、累计处置量、资源化利用率、
     * 本月新增固废数、本月完成订单数等关键指标。
     * <p>
     * <b>注意</b>：无任何请求参数，指标全部为平台级汇总，<b>无法按企业或地区下钻</b>；
     * 「累计处置量」是已完成订单的约定处置量之和（单位吨），
     * 与「资源化利用率」（按固废条数计算）口径不同。
     *
     * @return 平台概览数据，统一响应体 {@code Result}；
     *         {@code data} 为 {@link OverviewVO}，字段全部有值，<b>不会为 null</b>
     */
    @GetMapping("/public/statistics/overview")
    public Result<OverviewVO> overview(HttpServletRequest httpRequest) {
        enforceIpRateLimit(httpRequest);
        return Result.ok(statisticsService.getOverview());
    }

    /**
     * 获取京津冀三地区域统计
     * <p>
     * 分别统计北京、天津、河北三个区域的企业数量、固废发布量、
     * 处置量和处置率，用于区域对比分析。
     * <p>
     * <b>注意</b>：无请求参数，地区范围<b>写死在实现里</b>，不能通过入参扩大或缩小范围；
     * {@code data} 恒为 3 个元素且顺序固定（北京 → 天津 → 河北），
     * 某地区无数据时返回的是全 0 对象而不是被剔除，前端可直接按下标取用。
     * <p>
     * <b>注意</b>：处置率是跨表口径（订单约定量 ÷ 固废申报量），<b>可能大于 100</b>，
     * 前端不要做上限截断。
     *
     * @return 三地区域统计数据列表，统一响应体 {@code Result}；
     *         {@code data} 为 {@code List<RegionStatsVO>}，长度恒为 3，不会为 null
     */
    @GetMapping("/public/statistics/region")
    public Result<List<RegionStatsVO>> regionStats(HttpServletRequest httpRequest) {
        enforceIpRateLimit(httpRequest);
        return Result.ok(statisticsService.getRegionStats());
    }

    /**
     * 获取固废分类统计
     * <p>
     * 按一级分类汇总，包含分类名称、固废数量、总量，以及子分类明细。
     * <p>
     * <b>注意</b>：无请求参数；返回的是弱类型结构，
     * 元素 Map 的 key 为 {@code categoryName}、{@code categoryCode}、
     * {@code wasteCount}、{@code totalQuantity}、{@code children}，
     * 子元素为去掉 {@code children} 后的同名前四个键 —— 改名不会有编译期报错，务必与前端同步。
     * <p>
     * <b>注意</b>：固废数为 0 的子分类不会出现在 {@code children} 中，
     * 但为 0 的一级分类仍会返回，前端判断「该分类无数据」时不能只看 children 是否为空。
     *
     * @return 分类统计数据，嵌套包含子分类信息，统一响应体 {@code Result}；
     *         {@code data} 为元素 key 顺序固定的 List，无数据时为空列表（不是 null）
     */
    @GetMapping("/public/statistics/category")
    public Result<List<Map<String, Object>>> categoryStats(HttpServletRequest httpRequest) {
        enforceIpRateLimit(httpRequest);
        return Result.ok(statisticsService.getCategoryStats());
    }

    /**
     * 获取处置企业排名
     * <p>
     * 按完成订单数降序排列，包含企业名称、城市、完成订单数、
     * 总处置量和平均评分。
     * <p>
     * <b>注意</b>：无请求参数，<b>不支持下钻到单个企业</b>，也没有 TopN 限制；
     * 完成 0 单的企业同样在列表尾部返回。
     * <p>
     * <b>注意</b>：{@code avgRating} 只对「已完成且已评价」的订单求平均，
     * 与 {@code completedOrders} 的分母不同，前端若显示「平均分(共 N 单)」会产生误导。
     *
     * @return 企业排名列表，统一响应体 {@code Result}；{@code data} 为元素 key 顺序固定的 List，
     *         无处置企业时为空列表（不是 null）
     */
    @GetMapping("/public/statistics/ranking")
    public Result<List<Map<String, Object>>> ranking(HttpServletRequest httpRequest) {
        enforceIpRateLimit(httpRequest);
        return Result.ok(statisticsService.getEnterpriseRanking());
    }

    /**
     * 获取各城市的固废发布量
     * <p>
     * 供管理端「数据大屏」的城市柱状图使用。固废表没有城市字段，
     * 归属方式与口径见 {@link com.solidwaste.statistics.dto.CityStatsVO} 的类注释。
     * <p>
     * <b>注意</b>：只返回有固废的城市（不补齐空城市），按数量降序、数量相同按城市名排序；
     * 各城市之和恒等于概览接口的「固废发布总量」。
     *
     * @return 城市统计列表，统一响应体 {@code Result}；无固废时 {@code data} 为空列表（不是 null）
     */
    @GetMapping("/public/statistics/city")
    public Result<List<CityStatsVO>> cityStats(HttpServletRequest httpRequest) {
        enforceIpRateLimit(httpRequest);
        return Result.ok(statisticsService.getCityStats());
    }

    /**
     * 获取最近若干个自然月的订单趋势
     * <p>
     * 供管理端「数据大屏」的折线图使用。返回<b>连续自然月</b>（含当月），
     * 无数据的月份补 0，前端不需要自己补齐横轴。
     * <p>
     * <b>注意</b>：两个指标都按「事件发生月」归属 ——
     * {@code createdOrders} 按 {@code create_time}（含已取消订单）、
     * {@code completedOrders} 按 {@code complete_time}；
     * 因此某月「完成 &gt; 发布」是正常现象（上月创建、本月完成）。
     * <p>
     * <b>注意</b>：{@code months} 会被服务层夹到 1~24，传入超大值不会把整表拉进内存；
     * 传 0 或负数按 1 个月处理。
     *
     * @param months 回溯的月份数（含当月），默认 12
     * @return 按月升序的趋势列表，统一响应体 {@code Result}
     */
    @GetMapping("/public/statistics/order-trend")
    public Result<List<OrderTrendVO>> orderTrend(
            @RequestParam(value = "months", defaultValue = "12") int months,
            HttpServletRequest httpRequest) {
        enforceIpRateLimit(httpRequest);
        return Result.ok(statisticsService.getOrderTrend(months));
    }
}
