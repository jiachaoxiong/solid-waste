package com.solidwaste.statistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.enums.OrderStatusEnum;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.statistics.dto.CityStatsVO;
import com.solidwaste.statistics.dto.OrderTrendVO;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.ProducerOverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 数据统计服务实现
 * <p>
 * 提供平台多维度数据统计分析功能：
 * <ul>
 *   <li>概览统计：汇总企业数、固废数、处置量、利用率、本月新增</li>
 *   <li>区域统计：按北京、天津、河北三个区域对比分析</li>
 *   <li>分类统计：按固废一级分类汇总，包含子分类明细</li>
 *   <li>企业排名：按完成订单数降序排列处置企业</li>
 * </ul>
 * <p>
 * <b>实现约定（四个方法共用，改动前务必先读）</b>：
 * <ul>
 *   <li><b>纯内存聚合</b>：全部通过 MyBatis-Plus 的 {@code selectCount} / {@code selectList} 取数，
 *       再在 JVM 里用 Stream 过滤求和，<b>没有使用任何 SQL 聚合（GROUP BY / SUM）</b>。
 *       好处是逻辑直观、不需要维护 XML；代价是<b>每次调用都会把整表加载进内存</b>
 *       （固废表、订单表、企业表全量），数据量增长后这里会最先成为性能瓶颈。
 *       优化方向很明确：把过滤与求和下推到 SQL，或对结果加缓存。</li>
 *   <li><b>已加结果缓存（本次新增）</b>：五个无参方法与趋势方法都标注了
 *       {@code @Cacheable(value = "statistics")}，把「每个请求都全表扫描 + 内存聚合」
 *       降为「每个 TTL 周期一次」。TTL 取自 {@code spring.cache.redis.time-to-live}（30 分钟），
 *       因此统计数字最多滞后 30 分钟 —— 对平台概览与大屏可接受，
 *       但<b>不适用</b>于需要实时精确的场景（结算、对账）。
 *       <b>根本解法仍是聚合下推 SQL</b>，缓存只是把成本摊薄。</li>
 *   <li><b>只读、无事务</b>：本类未标注 {@code @Transactional}，四个方法都是只读查询。
 *       也因此多次查询之间<b>不保证快照一致</b>：并发写入时，「企业数」和「固废数」
 *       可能取自不同时刻，统计结果允许存在这种轻微偏差，不要当成 bug。</li>
 *   <li><b>状态码是硬编码字面量</b>：方法体内直接出现的 {@code 3} / {@code 5} 分别表示
 *       {@code WasteStatusEnum.COMPLETED}（固废已处置）与 {@code OrderStatusEnum.COMPLETED}
 *       （订单已完成）。本类<b>没有 import 这两个枚举</b>，一旦枚举取值调整，
 *       必须回来同步这些字面量 —— 编译器不会提醒。</li>
 *   <li><b>两个方法返回 {@code Map}</b>：{@link #getCategoryStats()} 与
 *       {@link #getEnterpriseRanking()} 用 {@code List<Map<String, Object>>} 返回，
 *       key 是<b>与前端口头约定的字符串</b>，没有 VO 兜底，改 key 名不会有编译错误，
 *       是模块里最容易踩的坑。两个方法都使用 {@code LinkedHashMap} 固定 key 顺序，便于排查。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@link OverviewVO} 的资源化利用率按固废<b>条数</b>计算，
 * 而 {@link RegionStatsVO} 的处置率按<b>重量（吨）</b>计算，
 * 两者口径不同、数值不可互相比较，前端也不应把它们放在同一张图里做同比。
 * <p>
 * <b>注意</b>：本类的方法<b>不抛业务异常</b>，无数据场景统一返回 0 值对象或空列表；
 * 但若数据库中固废的 {@code category_id}、订单的 {@code disposer_id} / {@code status}
 * 存在 NULL（表结构上并未约束非空），部分 Stream 表达式会发生拆箱/调用 NPE，
 * 详见各方法内的说明。
 *
 * @author solid-waste
 */
@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements StatisticsService {

    /**
     * 统计结果缓存区名称 —— 与企业信息缓存（{@code enterprise}）分开，
     * 便于在 {@code application.yml} 里给两者配不同的 TTL。
     * <p>
     * TTL 由 {@code spring.cache.redis.time-to-live} 统一控制（当前 30 分钟），
     * 因此统计数字最多滞后 30 分钟 —— 对「平台概览/大屏」这类聚合指标是可接受的，
     * 但<b>不要</b>把本缓存用在需要实时精确的场景（如结算、对账）。
     */
    public static final String CACHE_STATS = "statistics";

    /** 产生企业 Mapper —— 用于企业计数与「地区 → 企业ID集合」的换算 */
    private final ProducerEnterpriseMapper producerMapper;
    /** 处置企业 Mapper —— 用于处置企业计数与排名榜的候选集 */
    private final DisposerEnterpriseMapper disposerMapper;
    /** 固废信息 Mapper —— 概览/区域/分类三处统计的事实来源 */
    private final WasteInfoMapper wasteInfoMapper;
    /** 固废分类 Mapper —— 提供一级/二级分类目录，供分类统计聚合 */
    private final WasteCategoryMapper wasteCategoryMapper;
    /** 处置订单 Mapper —— 提供「处置量」与「企业排名」的原始数据 */
    private final DisposalOrderMapper orderMapper;

    /**
     * 获取平台数据概览
     * <p>
     * 统计以下指标：
     * <ul>
     *   <li>产生企业和处置企业总数</li>
     *   <li>累计发布固废数量</li>
     *   <li>累计处置量：汇总所有已完成订单（status=5）的处置量</li>
     *   <li>资源化利用率：已处置固废数（status=3）/ 总发布数 × 100%</li>
     *   <li>本月新增固废数和本月完成订单数</li>
     * </ul>
     * <p>
     * <b>口径与易踩坑处</b>：
     * <ul>
     *   <li>「累计处置量」按<b>重量</b>（吨）统计，「资源化利用率」按<b>条数</b>统计，
     *       两者口径不一致，<b>不可互相印证</b>。</li>
     *   <li>「累计发布固废数」是固废表<b>全表计数</b>，包含已下架(0)、待处置(1)、处置中(2)、已处置(3)，
     *       因此它比「当前市场在售数量」大，前端文案宜写「累计发布」而非「在售」。</li>
     *   <li>两个「本月」指标依赖 MySQL 的 {@code DATE_FORMAT(..., '%Y%m')} 与 {@code CURDATE()}，
     *       以<b>数据库服务器时区</b>为准；应用与库时区不同时，月初/月末会有一天偏差。
     *       这两个函数是 MySQL 方言，换数据库需要改写。</li>
     *   <li>「本月完成订单」统计的是 {@code complete_time} 落在本月的订单，
     *       而不是「本月创建」的订单，与「本月新增固废」（按 {@code create_time}）口径不同。</li>
     * </ul>
     * <p>
     * <b>注意</b>：本方法共发起 <b>6 次</b>数据库交互（3 次计数 + 3 次条件计数，
     * 其中已完成订单是整表 list 查询），且全部为实时计算、<b>无缓存</b>；
     * 作为公开看板接口被高频轮询时压力较大。
     * <p>
     * <b>注意</b>：已完成订单被<b>整表查出后在内存求和</b>，订单量大时内存占用可观；
     * 更合理的做法是在 SQL 侧 {@code SUM(agreed_quantity)}。
     *
     * @return 平台概览数据，{@link OverviewVO} 的 7 个字段全部会被赋值；
     *         比率为 0 值场景返回 {@code 0.0} 而不是 null 或 NaN，<b>本方法不会返回 null</b>
     */
    @Override
    @Cacheable(value = CACHE_STATS, key = "'overview'")
    public OverviewVO getOverview() {
        OverviewVO vo = new OverviewVO();
        // 统计企业总数
        // 三个全表计数：selectCount(null) 表示不加任何 WHERE 条件，统计的是"历史累计"而非"当前有效"
        vo.setTotalProducers(producerMapper.selectCount(null));
        vo.setTotalDisposers(disposerMapper.selectCount(null));
        // 固废同理：含已下架记录，故此处是"累计发布量"
        vo.setTotalWastePublished(wasteInfoMapper.selectCount(null));

        // 累计处置量：统计已完成订单的处置量
        // 这里用 list 把已完成订单全查出来再在内存求和；订单量级上来后应改为 SQL 的 SUM 聚合
        LambdaQueryWrapper<DisposalOrder> completedOrderWrapper = new LambdaQueryWrapper<>();
        completedOrderWrapper.eq(DisposalOrder::getStatus, 5); // 状态5=已完成
        List<DisposalOrder> completedOrders = orderMapper.selectList(completedOrderWrapper);
        // 三目判空后按 0 累加：agreedQuantity 允许为 null（历史订单可能未填约定量），
        // 若直接拆箱会抛 NPE，统计接口不应因个别脏数据整体失败
        double totalQty = completedOrders.stream()
                .mapToDouble(o -> o.getAgreedQuantity() != null ? o.getAgreedQuantity().doubleValue() : 0)
                .sum();
        vo.setTotalDisposalQuantity(totalQty);

        // 资源化利用率：已处置(status=3)固废数 / 总发布数 × 100%
        LambdaQueryWrapper<WasteInfo> disposedWrapper = new LambdaQueryWrapper<>();
        disposedWrapper.eq(WasteInfo::getStatus, 3); // 状态3=已处置
        Long disposedCount = wasteInfoMapper.selectCount(disposedWrapper);
        // 除零保护：平台刚上线、固废总数为 0 时直接给 0.0。
        // 这里对 Long 做 > 0 比较会触发自动拆箱，之所以安全是因为 selectCount 永远返回非 null
        if (vo.getTotalWastePublished() > 0) {
            // 分子分母都先转成 double 再除，避免整数除法把 99/100 截断成 0
            vo.setRecyclingRate(disposedCount.doubleValue() / vo.getTotalWastePublished() * 100);
        } else {
            // 0/0 在浮点下是 NaN，会污染 JSON 序列化结果，因此显式给 0.0
            vo.setRecyclingRate(0.0);
        }

        // 本月新增固废：使用MySQL DATE_FORMAT函数按月筛选
        LambdaQueryWrapper<WasteInfo> monthWrapper = new LambdaQueryWrapper<>();
        // 比较"年月"字符串（如 202507）而非构造时间区间，写法短但属于 MySQL 方言（DATE_FORMAT / CURDATE）
        // 注意：CURDATE() 取的是数据库服务器时间，与应用时区不一致时月初/月末会有偏差
        monthWrapper.apply("DATE_FORMAT(create_time,'%Y%m') = DATE_FORMAT(CURDATE(),'%Y%m')");
        vo.setNewWasteThisMonth(wasteInfoMapper.selectCount(monthWrapper));
        // 本月完成订单：按完成时间的月份筛选
        LambdaQueryWrapper<DisposalOrder> orderMonthWrapper = new LambdaQueryWrapper<>();
        orderMonthWrapper.eq(DisposalOrder::getStatus, 5);
        // 未完成订单的 complete_time 为 NULL，NULL 参与比较结果为 NULL 会被自动过滤，
        // 因此这里不用额外加 complete_time IS NOT NULL
        orderMonthWrapper.apply("DATE_FORMAT(complete_time,'%Y%m') = DATE_FORMAT(CURDATE(),'%Y%m')");
        vo.setCompletedOrdersThisMonth(orderMapper.selectCount(orderMonthWrapper));

        // 订单完成率：已完成订单数 ÷ 订单全表计数 × 100
        // 分母含已取消订单，与 recyclingRate 的"全量做分母"风格保持一致；
        // 分子直接复用上面已经查出来的 completedOrders 列表长度，不再多查一次库。
        Long totalOrders = orderMapper.selectCount(null);
        if (totalOrders != null && totalOrders > 0) {
            vo.setCompletionRate(completedOrders.size() * 100.0 / totalOrders);
        } else {
            // 平台刚上线、一单都没有时给 0.0：0/0 在浮点下是 NaN，会污染 JSON
            vo.setCompletionRate(0.0);
        }

        // 所有字段均已赋值（含除零兜底），无异常分支，直接返回
        return vo;
    }

    /**
     * 获取京津冀三地区域统计
     * <p>
     * 分别统计北京、天津、河北三个区域：
     * <ul>
     *   <li>产生企业和处置企业数量</li>
     *   <li>固废发布数量和总量（吨）</li>
     *   <li>已处置量和处置率（处置量/总量 × 100%）</li>
     * </ul>
     * <p>
     * <b>实现方式</b>：先把固废表与「已完成」订单表<b>各自整体读出一次</b>，
     * 再对每个地区在内存中按「该省产生企业ID集合」过滤。
     * 好处是避免了"每个地区各查一次固废/订单"的重复 IO；
     * 代价是<b>数据全量驻留内存</b>，且每个地区都要把同一份列表重新线性扫描一遍
     * （地区数 × 记录数 的复杂度）。
     * <p>
     * <b>注意</b>：
     * <ul>
     *   <li>地区名是<b>硬编码</b>的 {@code {"北京","天津","河北"}}，与库中 {@code province} 字段
     *       做等值匹配。库里若存的是「北京市」「河北省」等全称，该行指标会全为 0
     *       —— 这是本接口「三地都没数据」的最常见原因，排查时先核对字典值。</li>
     *   <li>返回列表<b>固定 3 个元素且顺序固定</b>（北京 → 天津 → 河北），
     *       无数据的地区也会返回（字段为 0），前端可按下标取值，但更稳妥的是按
     *       {@code regionName} 匹配。</li>
     *   <li>「已处置量」按订单的 {@code producerId}（<b>产废方</b>）归属到地区，
     *       而不是按处置企业所在地；换成 disposerId 会得到完全不同的分布。</li>
     *   <li>处置率是「订单约定处置量 ÷ 固废申报总量」的<b>跨表口径</b>，
     *       分子分母来自不同表、不同业务字段，因此<b>可能大于 100%</b>，前端不要截断。</li>
     * </ul>
     * <p>
     * <b>注意</b>：{@code regionProducerIds} 是 {@code ArrayList}，{@code contains}
     * 为 O(n) 线性查找；地区内企业数较多时，这里的过滤是整条链路的主要耗时点
     * （改用 {@code HashSet} 可降为 O(1)）。
     * <p>
     * <b>注意</b>：若订单表中存在 {@code producer_id} 为 NULL 的脏数据，
     * {@code contains(null)} 返回 false 而<b>不会报错</b>，这类订单会被静默丢弃、不计入任何地区。
     *
     * @return 三地区域统计列表，长度恒为 {@code 3}，顺序与 {@code regions} 数组一致；
     *         无任何数据时返回三条全 0 对象而不是空列表，<b>本方法不会返回 null</b>
     */
    @Override
    @Cacheable(value = CACHE_STATS, key = "'region'")
    public List<RegionStatsVO> getRegionStats() {
        // 地区列表硬编码：取值必须与库中 province 字段完全一致（含"市/省"后缀），顺序即返回顺序
        String[] regions = {"北京", "天津", "河北"};
        // 一次性取出全量固废与全量"已完成"订单，之后的每个地区都在内存里过滤，
        // 避免在地区循环中重复查库（用内存换 IO，代价是数据量大时占用高）
        List<WasteInfo> allWaste = wasteInfoMapper.selectList(null);
        List<DisposalOrder> completedOrders = orderMapper.selectList(
                new LambdaQueryWrapper<DisposalOrder>().eq(DisposalOrder::getStatus, 5));

        List<RegionStatsVO> stats = new ArrayList<>();
        for (String region : regions) {
            // 每个地区都 new 一个 VO：即使该地区完全没有数据也会返回全 0 记录，
            // 从而保证前端拿到的永远是固定 3 条、可按下标渲染
            RegionStatsVO vo = new RegionStatsVO();
            vo.setRegionName(region);

            // 统计产生企业数
            // 计数交给数据库 count，不加载实体，比 selectList().size() 省内存与网络开销
            LambdaQueryWrapper<ProducerEnterprise> pWrapper = new LambdaQueryWrapper<>();
            pWrapper.eq(ProducerEnterprise::getProvince, region);
            vo.setProducerCount(producerMapper.selectCount(pWrapper));

            // 统计处置企业数
            LambdaQueryWrapper<DisposerEnterprise> dWrapper = new LambdaQueryWrapper<>();
            dWrapper.eq(DisposerEnterprise::getProvince, region);
            vo.setDisposerCount(disposerMapper.selectCount(dWrapper));

            // 统计固废数和总量
            // 固废表本身没有 province 字段，只能通过"产生企业 → 其名下固废"的间接关系归属到地区，
            // 所以这里要用与上面完全相同的条件再查一次企业表，只为了拿到企业ID列表
            List<Long> regionProducerIds = producerMapper.selectList(
                    new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getProvince, region))
                    .stream().map(ProducerEnterprise::getId).collect(Collectors.toList());
            // 内存过滤该省的固废；regionProducerIds 为 ArrayList，contains 是线性查找（此处为性能热点）
            List<WasteInfo> regionWaste = allWaste.stream()
                    .filter(w -> regionProducerIds.contains(w.getProducerId()))
                    .collect(Collectors.toList());
            // 固废条数不限状态：已下架、处置中的固废都会计入"固废发布数"，与概览的"累计发布"口径一致
            vo.setWasteCount((long) regionWaste.size());
            // 重量求和同样做 null 兜底（quantity 允许为空，按 0 吨计），再包成 BigDecimal 以匹配 VO 字段类型
            vo.setTotalQuantity(BigDecimal.valueOf(
                    regionWaste.stream().mapToDouble(w -> w.getQuantity() != null ? w.getQuantity().doubleValue() : 0).sum()));

            // 已处置量
            // 归属维度用的是订单的 producerId（产废方），即"这个地区产生了多少被处置的量"，
            // 而不是 disposerId（处置企业所在地）—— 换维度结论会完全不同
            // 取的是订单的"约定处置量"而非固废的实际数量，与分母口径不同，故下方处置率可能超过 100%
            double disposedQty = completedOrders.stream()
                    .filter(o -> regionProducerIds.contains(o.getProducerId()))
                    .mapToDouble(o -> o.getAgreedQuantity() != null ? o.getAgreedQuantity().doubleValue() : 0)
                    .sum();
            vo.setDisposedQuantity(BigDecimal.valueOf(disposedQty));
            // 除零保护：该地区没有任何固废（或总重为 0）时处置率记为 0.0，
            // 否则 0/0 会得到 NaN 并被写进 JSON 响应体
            if (vo.getTotalQuantity() != null && vo.getTotalQuantity().doubleValue() > 0) {
                // 分子分母统一用 double 计算，避免整数除法把小于 1 的比例截断为 0
                vo.setDisposalRate(disposedQty / vo.getTotalQuantity().doubleValue() * 100);
            } else {
                vo.setDisposalRate(0.0);
            }
            // 顺序即 regions 数组顺序（北京 → 天津 → 河北），前端可依赖该顺序
            stats.add(vo);
        }
        return stats;
    }

    /**
     * 获取固废分类统计
     * <p>
     * 按一级分类汇总，统计每个分类下的固废数量和总量。
     * 返回嵌套结构，每个一级分类包含其子分类的明细数据。
     * <p>
     * <b>返回结构（Map 的 key 约定，前端按此取值，改名属破坏性变更）</b>：
     * <pre>
     * [
     *   { "categoryName":  "一级分类名称",
     *     "categoryCode":  "一级分类编码",
     *     "wasteCount":    含全部子分类的固废条数,   // Long
     *     "totalQuantity": 含全部子分类的固废总重,   // BigDecimal，单位吨
     *     "children": [                            // 子分类明细，可能为空数组
     *       { "categoryName":..., "categoryCode":..., "wasteCount":..., "totalQuantity":... }
     *     ] }
     * ]
     * </pre>
     * <b>注意（父子处理方式不一致）</b>：
     * <ul>
     *   <li>子分类中 {@code wasteCount == 0} 的会被<b>过滤掉</b>，
     *       因此 {@code children} 只反映"有数据"的子分类，<b>不能用来枚举分类目录</b>。</li>
     *   <li>一级分类<b>不做过滤</b>，即使 {@code wasteCount} 为 0 也会返回，
     *       前端不能只凭 {@code children} 为空就断定该一级分类无数据。</li>
     * </ul>
     * <p>
     * <b>注意</b>：统计范围是固废表的<b>全部记录</b>（不限状态），
     * 已下架(0)的固废同样计入数量与重量。
     * <p>
     * <b>注意</b>：一级分类汇总值 = 自身挂载的固废 + 所有子分类的固废，
     * 因此它<b>不小于</b> children 中各子分类数值之和（因为一级分类自身可能直接挂固废）。
     * <p>
     * <b>注意</b>：本方法存在明显的 <b>N+1 查询</b>：每个一级分类查一次子分类列表，
     * 每个子分类再 {@code selectById} 一次。分类数不多时无感，分类扩张后应改为一次全量查出再内存分组。
     * <p>
     * <b>注意</b>：子分类汇总使用了 {@code w.getCategoryId().equals(childId)}，
     * 以实体字段作为调用方 —— 若固废表中存在 {@code category_id} 为 NULL 的脏数据，
     * 此处会抛 <b>NullPointerException</b>（而父级汇总用的 {@code contains} 是 null 安全的），
     * 两处写法不一致，属于潜在缺陷。
     *
     * @return 分类统计列表，每个元素包含 categoryName、categoryCode、wasteCount、
     *         totalQuantity 和 children 子分类；
     *         元素为 {@code LinkedHashMap}（key 顺序固定，便于前端与日志排查）；
     *         无任何一级分类时返回<b>空列表</b>而不是 null
     */
    @Override
    @Cacheable(value = CACHE_STATS, key = "'category'")
    public List<Map<String, Object>> getCategoryStats() {
        List<Map<String, Object>> result = new ArrayList<>();
        // 获取所有一级分类
        // parentId = 0（而不是 null）是"一级分类"的约定值，与 t_waste_category 的数据约定保持一致
        List<WasteCategory> parents = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, 0));
        // 固废只整体查一次，后面所有分类的统计都在内存里做，避免"每个分类各查一次固废表"
        // 注意：allWaste 含全部状态的固废，已下架的也会计入分类统计
        List<WasteInfo> allWaste = wasteInfoMapper.selectList(null);

        for (WasteCategory parent : parents) {
            // 用 LinkedHashMap 而非 HashMap：保证 JSON 序列化后 key 顺序与写入顺序一致，
            // 方便前端与排查时肉眼比对（HashMap 的顺序不可预期）
            Map<String, Object> parentMap = new LinkedHashMap<>();
            parentMap.put("categoryName", parent.getCategoryName());
            parentMap.put("categoryCode", parent.getCategoryCode());

            // 统计该一级分类下所有子分类的固废总数
            // 只查"直接子分类"即可：本项目分类为两级结构，无需递归展开
            List<Long> childIds = wasteCategoryMapper.selectList(
                    new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, parent.getId()))
                    .stream().map(WasteCategory::getId).collect(Collectors.toList());
            childIds.add(parent.getId()); // 也包含一级分类ID（以防有固废直接关联一级分类）
            // 上面这行直接 add 依赖 Collectors.toList() 返回的是可变集合（当前实现为 ArrayList），
            // 若将来改成 Stream.toList()（不可变）会在此抛 UnsupportedOperationException

            // 同一份 allWaste 被过滤两遍：一遍数条数、一遍求重量和；
            // childIds 的 contains 为线性查找，分类与固废数量增长时这里是主要开销
            long count = allWaste.stream().filter(w -> childIds.contains(w.getCategoryId())).count();
            double qty = allWaste.stream().filter(w -> childIds.contains(w.getCategoryId()))
                    .mapToDouble(w -> w.getQuantity() != null ? w.getQuantity().doubleValue() : 0).sum();
            // 一级分类的汇总值 = 自身 + 所有子分类，与 children 的数字之和口径一致（但不受 0 值过滤影响）
            parentMap.put("wasteCount", count);
            // 重量做 null 兜底（quantity 可空，按 0 吨计），统一转 BigDecimal（单位：吨）
            parentMap.put("totalQuantity", BigDecimal.valueOf(qty));

            // 子分类明细
            List<Map<String, Object>> children = new ArrayList<>();
            for (Long childId : childIds) {
                // childIds 里混入了父分类自身，这里跳过，避免把一级分类当成自己的子分类重复输出
                if (childId.equals(parent.getId())) continue;
                // 逐个 selectById 取子分类名称，构成 N+1 查询
                WasteCategory child = wasteCategoryMapper.selectById(childId);
                // 统计条件从"包含父ID的集合"收窄为"精确等于该子分类ID"，因此各子分类之间不会互相污染
                long childCount = allWaste.stream().filter(w -> w.getCategoryId().equals(childId)).count();
                double childQty = allWaste.stream().filter(w -> w.getCategoryId().equals(childId))
                        .mapToDouble(w -> w.getQuantity() != null ? w.getQuantity().doubleValue() : 0).sum();
                // 零数据子分类直接丢弃：避免前端图表出现大量值为 0 的图例项
                if (childCount > 0) {
                    Map<String, Object> childMap = new LinkedHashMap<>();
                    childMap.put("categoryName", child.getCategoryName());
                    childMap.put("categoryCode", child.getCategoryCode());
                    childMap.put("wasteCount", childCount);
                    childMap.put("totalQuantity", BigDecimal.valueOf(childQty));
                    children.add(childMap);
                }
            }
            // 即使一个子分类都没有数据，也要放入空数组而不是 null，方便前端统一用 .length 判断
            parentMap.put("children", children);
            result.add(parentMap);
        }
        return result;
    }

    /**
     * 获取处置企业排名
     * <p>
     * 按完成订单数降序排列。每个企业包含：
     * <ul>
     *   <li>enterpriseId / enterpriseName / city：企业基本信息</li>
     *   <li>completedOrders：已完成订单数</li>
     *   <li>totalDisposalQuantity：总处置量（吨）</li>
     *   <li>avgRating：平均评分（保留一位小数）</li>
     * </ul>
     * <p>
     * <b>返回结构（Map 的 key 约定，前端按此取值，改名不会有编译期报错）</b>：
     * <ul>
     *   <li>{@code enterpriseId}：Long，处置企业主键</li>
     *   <li>{@code enterpriseName}：String，企业名称，库中未填时可能为 null</li>
     *   <li>{@code city}：String，所在城市，库中未填时可能为 null</li>
     *   <li>{@code completedOrders}：Long，已完成订单数，<b>排序键</b>；
     *       实现内部会把该值强转回 Long 做比较，类型不能被改成 Integer/String</li>
     *   <li>{@code totalDisposalQuantity}：BigDecimal，已完成订单的约定处置量合计，单位吨</li>
     *   <li>{@code avgRating}：Double，四舍五入到 1 位小数；没有任何评价时为 {@code 0.0}</li>
     * </ul>
     * <p>
     * <b>注意</b>：
     * <ul>
     *   <li>榜单包含<b>全部处置企业</b>（不限企业状态），完成 0 单的企业同样在列表中，
     *       只是排序后落在最后；<b>不做 TopN 截断</b>，需要多少条由前端自行截取。</li>
     *   <li>排序<b>只按 {@code completedOrders} 降序</b>，并列时没有第二排序键，
     *       因此处置量更大的企业不一定排得更前，顺序对前端而言无业务含义。</li>
     *   <li>{@code avgRating} 只统计「已完成<b>且 rating 非空</b>」的订单，
     *       其分母与 {@code completedOrders} <b>不同</b>：10 单里只有 2 单被评价时，
     *       平均分反映的是这 2 单。前端若展示「平均分（共 N 单）」会产生误导。</li>
     * </ul>
     * <p>
     * <b>注意</b>：实现会加载<b>全部订单</b>（不限于已完成），并对每个处置企业把该列表
     * 重新扫描 <b>3 遍</b>（订单数、处置量、平均分），整体复杂度约为
     * {@code 企业数 × 订单数 × 3}；处置企业与订单规模上去后这里是最需要优化的方法。
     * <p>
     * <b>注意</b>：过滤条件 {@code o.getDisposerId().equals(...)} 以实体字段为调用方，
     * 若订单表存在 {@code disposer_id} 为 NULL 的脏数据会抛 <b>NullPointerException</b>；
     * 同理 {@code o.getStatus() == 5} 会对 Integer 拆箱，{@code status} 为 NULL 时同样抛 NPE。
     *
     * @return 企业排名列表，按 {@code completedOrders} 降序；
     *         元素为 {@code LinkedHashMap}（key 顺序固定）；
     *         无任何处置企业时返回<b>空列表</b>而不是 null
     */
    @Override
    @Cacheable(value = CACHE_STATS, key = "'ranking'")
    public List<Map<String, Object>> getEnterpriseRanking() {
        List<Map<String, Object>> result = new ArrayList<>();
        // 全表加载处置企业与全部订单（此处未按状态预筛，状态过滤放到下面的 Stream 里做）
        // 注意：后续每个企业都要完整遍历一遍 allOrders，属"一次取数 + 多次线性过滤"的典型写法
        List<DisposerEnterprise> disposers = disposerMapper.selectList(null);
        List<DisposalOrder> allOrders = orderMapper.selectList(null);

        for (DisposerEnterprise d : disposers) {
            // LinkedHashMap 保证字段顺序稳定，便于前端调试与日志排查时肉眼比对
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("enterpriseId", d.getId());
            map.put("enterpriseName", d.getEnterpriseName());
            map.put("city", d.getCity());
            // 注意：完成订单数为 0 的企业也会进入结果列表，只是排序后落在最后

            // 已完成订单数
            // status == 5 即 OrderStatusEnum.COMPLETED（订单已完成）；此处为字面量，改枚举取值时需同步
            // 用 equals 比较处置企业ID 而非 ==：d.getId() 是 Long 包装类型，== 在超出 Integer 缓存范围时会误判
            long completedCount = allOrders.stream()
                    .filter(o -> o.getDisposerId().equals(d.getId()) && o.getStatus() == 5)
                    .count();
            map.put("completedOrders", completedCount);

            // 总处置量
            // 与上面完全相同的过滤条件，再遍历一次求"约定处置量"之和；
            // 两处条件必须同步修改，否则会出现"订单数达标但处置量为 0"的矛盾数据
            double totalQty = allOrders.stream()
                    .filter(o -> o.getDisposerId().equals(d.getId()) && o.getStatus() == 5)
                    .mapToDouble(o -> o.getAgreedQuantity() != null ? o.getAgreedQuantity().doubleValue() : 0)
                    .sum();
            // agreedQuantity 可空（未填约定量时），null 按 0 吨累加，避免拆箱 NPE
            map.put("totalDisposalQuantity", BigDecimal.valueOf(totalQty));

            // 平均评分
            // 额外过滤 rating != null：未评价的订单不参与平均分，否则会被当成 0 分严重拉低结果
            double avgRating = allOrders.stream()
                    .filter(o -> o.getDisposerId().equals(d.getId()) && o.getStatus() == 5 && o.getRating() != null)
                    .mapToInt(DisposalOrder::getRating)
                    .average().orElse(0);
            // 流为空时 average() 返回空 Optional，orElse(0) 兜底为 0，不会抛异常
            // 四舍五入保留 1 位小数：先乘 10 取整再除以 10.0；
            // 必须写 10.0，写成 10 会变成整数除法把小数位全部丢掉
            map.put("avgRating", Math.round(avgRating * 10) / 10.0);

            result.add(map);
        }
        // 按完成订单数降序排列
        // b 在前、a 在后即降序；把 Object 强转回 Long 是安全的 —— 上面 put 进去的就是 long 装箱后的 Long
        // 注意：仅按完成订单数排序，并列时顺序取决于上游数据库返回顺序，无业务含义
        result.sort((a, b) -> Long.compare(
                (Long) b.get("completedOrders"),
                (Long) a.get("completedOrders")));
        return result;
    }

    /**
     * 获取<b>某个产生企业自己的</b>工作台概览（按企业过滤，不是全表计数）
     * <p>
     * 与 {@link #getOverview()} 的本质区别：那个是平台级全表计数，供官网/管理端使用；
     * 本方法是"我这个企业有多少"，供产生企业端工作台使用。两者口径不可互换 ——
     * 历史上工作台误用了平台概览，导致新企业看到"我的固废 11 条"（那是全平台的数）。
     * <p>
     * <b>两个指标的口径与取数</b>：
     * <ul>
     *   <li><b>我的固废</b>：{@code producer_id = 企业ID} 且 {@code status != 0}。
     *       之所以排除已下架(0)，是为了与「我的固废」列表页
     *       （{@code WasteController#listByProducer} 的 {@code status != 0}）保持<b>同一个口径</b>，
     *       否则会出现"卡片显示 N 条、点进列表却是空的"。已处置(3) 的历史固废仍计入。</li>
     *   <li><b>合作处置企业</b>：取该企业的订单后，对 {@code disposer_id} 在内存去重。
     *       <b>排除已取消订单</b>：取消意味着并未真正合作，计入会让"合作过的处置企业"虚高。</li>
     * </ul>
     * <p>
     * <b>注意（扩展性）</b>：与类注释所述一致，本方法同样是"取数 + 内存聚合"，
     * 没有下推到 SQL 的 {@code COUNT(DISTINCT ...)}。企业订单量很大时应改写为聚合查询；
     * 当前实现与本文件其余方法保持同一风格，便于统一优化。
     * <p>
     * <b>注意（边界）</b>：入参为 null 时两个 {@code eq(..., null)} 条件匹配不到任何行，
     * 因此返回两个 0 而不是抛异常或全表返回；空结果也绝不会变成 null。
     *
     * @param producerEnterpriseId 产生企业ID（{@code t_producer_enterprise.id}）
     * @return 企业自身口径的概览，字段全部有值，<b>不会为 null</b>
     */
    @Override
    public ProducerOverviewVO getProducerOverview(Long producerEnterpriseId) {
        ProducerOverviewVO vo = new ProducerOverviewVO();

        // 我的固废：按 producer_id 过滤（不是 selectCount(null)），并排除已下架，口径与列表页一致
        vo.setMyWasteCount(wasteInfoMapper.selectCount(
                new LambdaQueryWrapper<WasteInfo>()
                        .eq(WasteInfo::getProducerId, producerEnterpriseId)
                        .ne(WasteInfo::getStatus, 0)));

        // 合作处置企业：只取该企业的订单，排除已取消后按处置企业去重
        // 注意：这里刻意【不】用 .select(DisposalOrder::getDisposerId) 只查一列 ——
        // 该重载会在构造 wrapper 时就立刻把方法引用解析成列名（需要 MyBatis-Plus 的
        // TableInfo 缓存，纯单元测试环境下没有），而 eq/ne 是延迟解析的，因此
        // 只查一列会让本方法无法被单元测试覆盖。与类注释一致：本项目统一采用
        // "取数 + 内存聚合"，将来要优化成 SQL 的 COUNT(DISTINCT ...) 时应整体改写。
        List<DisposalOrder> orders = orderMapper.selectList(
                new LambdaQueryWrapper<DisposalOrder>()
                        .eq(DisposalOrder::getProducerId, producerEnterpriseId)
                        .ne(DisposalOrder::getStatus, OrderStatusEnum.CANCELLED.getCode()));

        // 用 equals 而非 == 比较可能的 null 值：disposer_id 在表结构上可空，
        // 脏数据（没有承接企业）应被跳过而不是让整个接口抛 NPE
        long partnerCount = orders.stream()
                .map(DisposalOrder::getDisposerId)
                .filter(Objects::nonNull)
                .distinct()
                .count();
        vo.setPartnerDisposers(partnerCount);

        return vo;
    }

    /**
     * 获取各城市的固废发布量（管理端数据大屏的城市柱状图）
     * <p>
     * <b>实现方式</b>：先把固废表与产生企业表<b>各整体读一次</b>，
     * 在内存里建立「企业ID → 城市」映射后分组计数 —— 与本类其余方法一样是"取数 + 内存聚合"，
     * 刻意没有下推成 SQL 的 {@code GROUP BY}。之所以先建映射而不是逐条查企业：
     * 逐条查会退化成 N+1（13 条固废就是 13 次查询）。
     * <p>
     * <b>口径</b>：固废全表（含已下架），保证各城市之和等于概览里的「固废发布总量」；
     * 归属不上的归入 {@link #UNKNOWN_CITY}，不丢弃。
     * <p>
     * <b>注意</b>：排序做了两级（数量降序 → 城市名升序），
     * 目的是让同一份数据每次返回的顺序<b>完全一致</b>；少了第二级，
     * 数量并列的城市每次顺序可能不同，前端图表会莫名跳动。
     *
     * @return 城市统计列表；无固废时返回空列表（不是 null）
     */
    @Override
    @Cacheable(value = CACHE_STATS, key = "'city'")
    public List<CityStatsVO> getCityStats() {
        // 固废全表：口径与 totalWastePublished 一致，含已下架
        List<WasteInfo> allWaste = wasteInfoMapper.selectList(null);

        // 企业ID → 城市名；城市为空的企业用「未知」占位
        Map<Long, String> cityOfProducer = producerMapper.selectList(null).stream()
                .filter(p -> p.getId() != null)
                .collect(Collectors.toMap(
                        ProducerEnterprise::getId,
                        p -> (p.getCity() == null || p.getCity().isBlank()) ? UNKNOWN_CITY : p.getCity(),
                        // 理论上 id 唯一，重复时保留先出现的一条，避免整个接口因脏数据抛 IllegalStateException
                        (first, second) -> first));

        Map<String, Long> counts = new HashMap<>();
        for (WasteInfo waste : allWaste) {
            // producer_id 可能为 null（表结构上可空）：getOrDefault 对 null key 同样安全，归入「未知」
            String city = cityOfProducer.getOrDefault(waste.getProducerId(), UNKNOWN_CITY);
            counts.merge(city, 1L, Long::sum);
        }

        return counts.entrySet().stream()
                .map(entry -> {
                    CityStatsVO vo = new CityStatsVO();
                    vo.setCityName(entry.getKey());
                    vo.setWasteCount(entry.getValue());
                    return vo;
                })
                .sorted(Comparator.comparing(CityStatsVO::getWasteCount).reversed()
                        .thenComparing(CityStatsVO::getCityName))
                .collect(Collectors.toList());
    }

    /**
     * 获取最近若干个自然月的订单趋势（管理端数据大屏的折线图）
     * <p>
     * <b>实现方式</b>：只查<b>时间窗口内</b>的订单，而不是像本类其余方法那样整表加载 ——
     * 趋势图用不到窗口外的历史数据，这里顺手把范围收窄，也顺便示范了"下推过滤条件"的做法。
     * <p>
     * <b>注意（SQL 条件的括号问题）</b>：窗口条件是一个 {@code OR}
     * （订单可能"窗口内创建"或"窗口内完成"）。这里用 {@code wrapper.and(w -> ...)} 把它
     * <b>整体包成一组</b>，否则 MyBatis-Plus 追加的逻辑删除条件会与 OR 混在一起，
     * 变成 {@code create_time >= ? OR complete_time >= ? AND deleted = 0} —— 优先级导致
     * 已删除的订单被算进来。这是本工程用 OR 条件时最容易踩的坑。
     * <p>
     * <b>注意</b>：跨月归属按「事件发生月」：{@code create_time} 归创建月、
     * {@code complete_time} 归完成月，因此某月"完成 &gt; 发布"是正常现象。
     * <p>
     * <b>注意</b>：月份用 {@code YearMonth.from(...)} 按<b>应用 JVM 时区</b>换算，
     * 与概览接口里用 MySQL {@code CURDATE()} 的"本月"不同源，跨月边界可能差一天。
     *
     * @param months 回溯的月份数（含当月），会被夹到 1~{@link StatisticsService#MAX_TREND_MONTHS}
     * @return 按月升序的趋势列表，长度恒为夹取后的 months；无订单时为全 0 序列（不是空列表）
     */
    @Override
    @Cacheable(value = CACHE_STATS, key = "'orderTrend:' + #months")
    public List<OrderTrendVO> getOrderTrend(int months) {
        // 上限保护：外部传 10000 也不会把整张订单表拉进内存
        int window = Math.max(1, Math.min(months, StatisticsService.MAX_TREND_MONTHS));
        YearMonth endMonth = YearMonth.now();
        YearMonth startMonth = endMonth.minusMonths(window - 1L);

        LocalDateTime windowStart = startMonth.atDay(1).atStartOfDay();
        List<DisposalOrder> orders = orderMapper.selectList(
                new LambdaQueryWrapper<DisposalOrder>()
                        .and(w -> w.ge(DisposalOrder::getCreateTime, windowStart)
                                .or().ge(DisposalOrder::getCompleteTime, windowStart)));

        // 先按月份顺序铺满整个窗口（桶），保证没数据的月份也会以 0 出现
        Map<String, long[]> buckets = new LinkedHashMap<>();
        for (int i = 0; i < window; i++) {
            buckets.put(startMonth.plusMonths(i).toString(), new long[2]); // [0]=创建数 [1]=完成数
        }

        for (DisposalOrder order : orders) {
            if (order.getCreateTime() != null) {
                long[] bucket = buckets.get(YearMonth.from(order.getCreateTime()).toString());
                // 窗口外的月份直接跳过（OR 条件可能把"窗口内完成但更早创建"的订单捞进来）
                if (bucket != null) {
                    bucket[0]++;
                }
            }
            if (order.getCompleteTime() != null) {
                long[] bucket = buckets.get(YearMonth.from(order.getCompleteTime()).toString());
                if (bucket != null) {
                    bucket[1]++;
                }
            }
        }

        List<OrderTrendVO> trend = new ArrayList<>(buckets.size());
        buckets.forEach((month, counts) -> {
            OrderTrendVO vo = new OrderTrendVO();
            vo.setMonth(month);
            vo.setCreatedOrders(counts[0]);
            vo.setCompletedOrders(counts[1]);
            trend.add(vo);
        });
        return trend;
    }

    /** 固废无法归属到任何城市时的占位名 —— 用「未知」而不是丢弃，保证各城市之和等于总数 */
    private static final String UNKNOWN_CITY = "未知";
}
