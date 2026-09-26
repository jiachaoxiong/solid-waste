package com.solidwaste.transport.service.impl;

import cn.hutool.json.JSONUtil;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.enums.CityGeoEnum;
import com.solidwaste.common.util.GeoUtil;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.transport.dto.RouteQueryDTO;
import com.solidwaste.transport.dto.RouteResultVO;
import com.solidwaste.transport.entity.TransportRoute;
import com.solidwaste.transport.mapper.RouteMapper;
import com.solidwaste.transport.service.RouteService;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.TimeUnit;

/**
 * 运输路线服务实现
 * ★★★ 使用Redis缓存运输路线数据，避免重复调用GIS服务
 *
 * 缓存策略：
 * - Key格式: route:{起点lng}:{起点lat}:{终点lng}:{终点lat}
 * - TTL: 24小时
 * - 命中缓存直接返回，未命中则计算后写入Redis
 * <p>
 * 计算口径与成本假设（与 {@code GeoUtil} 保持一致，改参数需两处同步）：
 * <ul>
 *   <li><b>距离</b>：Haversine 半正矢公式算出的球面直线距离，地球半径取 6371km，坐标为 WGS-84；
 *       它<b>不是</b>道路实际里程，不含绕行系数，通常偏小。</li>
 *   <li><b>时间</b>：距离 ÷ 60km/h（平均时速，未考虑装卸与拥堵）。</li>
 *   <li><b>成本</b>：距离 × {@link #COST_PER_KM}（8 元/公里，常量在本类中）。</li>
 *   <li>对外输出的三个数值统一四舍五入保留 2 位小数。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>
 * <ol>
 *   <li>缓存 Key 由坐标 {@code BigDecimal} 的字面量拼接而成，同一地点若小数位数不同
 *       （116.40 与 116.4000）会生成两条缓存键，导致缓存形同未命中、重复落库。</li>
 *   <li>只有缓存未命中的那一次请求会写 {@code t_transport_route}，
 *       该表记录的是「计算流水」，行数小于接口调用次数属正常现象。</li>
 *   <li>{@link #calculateRouteByOrder(Long)} 内部自行拼装查询参数，绕过了 Bean Validation；
 *       因此该方法自己校验「订单 / 固废 / 处置企业是否都存在」与「经纬度是否齐全」，
 *       缺任一条件时抛 {@link BusinessException} 并说明缺的是什么（原先是一路带到公式里抛空指针，
 *       被兜底处理器包装成 500「服务器内部错误」，用户看不出该去补什么）。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RouteServiceImpl implements RouteService {

    private final RedisTemplate<String, String> redisTemplate;
    private final RouteMapper routeMapper;
    private final DisposalOrderMapper orderMapper;
    private final WasteInfoMapper wasteInfoMapper;
    private final ProducerEnterpriseMapper producerMapper;
    private final DisposerEnterpriseMapper disposerMapper;

    private static final String ROUTE_KEY_PREFIX = "route:";
    private static final long ROUTE_CACHE_TTL_HOURS = 24;
    private static final double COST_PER_KM = 8.0; // 每公里运输成本8元

    /**
     * 计算运输路线（Redis缓存优先）
     * <p>
     * 处理流程：
     * <ol>
     *   <li>构建缓存Key：route:{起点经度}:{起点纬度}:{终点经度}:{终点纬度}</li>
     *   <li>查询Redis缓存，命中则直接返回（标记 fromCache=true）</li>
     *   <li>缓存未命中则使用Haversine公式计算球面距离</li>
     *   <li>估算运输时间（默认平均速度60km/h）和成本（默认8元/km）</li>
     *   <li>持久化路线数据到MySQL</li>
     *   <li>写入Redis缓存（TTL=24小时）</li>
     * </ol>
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>缓存 Key 直接使用 {@code BigDecimal} 的字符串形式，坐标小数位数不同即视为不同路线；
     *       坐标任一为 null 时，{@code null} 会被拼进 Key，随后在公式计算处抛空指针。</li>
     *   <li>命中缓存时<b>不会</b>写 {@code t_transport_route}，因此该表的行数少于调用次数。</li>
     *   <li>本方法未加 {@code @Transactional}：先落库再写 Redis，若 Redis 写入失败，
     *       已插入的路线记录不会回滚，会出现「库里有、缓存没有」的状态。</li>
     * </ul>
     *
     * @param query 路线查询参数，包含起终点经纬度
     * @return 路线结果，含距离(km)、预估时间(h)、预估成本(元)、是否来自缓存
     * @throws NullPointerException 起终点任一坐标为 null
     */
    @Override
    public RouteResultVO calculateRoute(RouteQueryDTO query) {
        // 1. 构建Redis缓存Key：route:{lng}:{lat}:{lng}:{lat}
        //    注意：这里用的是 BigDecimal 的 toString 结果，小数位数（scale）会参与拼串，
        //    116.40 与 116.4000 会生成两个不同的 Key —— 调用方需保持坐标精度一致，否则缓存命中率下降。
        String cacheKey = String.format("%s%s:%s:%s:%s",
                ROUTE_KEY_PREFIX,
                query.getOriginLng(), query.getOriginLat(),
                query.getDestLng(), query.getDestLat());

        // 2. ★ 优先查询Redis缓存
        //    缓存中存的是上次计算结果序列化后的 JSON；命中即可省掉距离计算与一次数据库插入
        String cached = redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            log.info("运输路线命中Redis缓存: {}", cacheKey);
            // 反序列化后强制把 fromCache 置为 true —— 缓存里存的这份 JSON 当时写的是 false，
            // 若不覆盖，前端会误以为这是本次实时计算的结果
            RouteResultVO result = JSONUtil.toBean(cached, RouteResultVO.class);
            result.setFromCache(true);
            return result;
        }

        // 3. 缓存未命中，使用Haversine公式计算距离
        //    得到的是两点间的球面直线距离，不含道路绕行系数，仅用于成本量级预估
        log.info("运输路线缓存未命中，开始计算: {}", cacheKey);
        double distanceKm = GeoUtil.calculateDistance(
                query.getOriginLng().doubleValue(), query.getOriginLat().doubleValue(),
                query.getDestLng().doubleValue(), query.getDestLat().doubleValue());
        // 时间按平均时速 60km/h 估算（未计入装卸、排队与拥堵时间）
        double estimatedHours = GeoUtil.estimateTime(distanceKm, 60);
        // 成本按 8 元/公里 估算，单价取自本类常量，便于后续统一调价
        double estimatedCost = GeoUtil.estimateCost(distanceKm, COST_PER_KM);

        // 4. 构建结果
        //    三个数值统一保留 2 位小数，避免 123.45678901 这类浮点尾数直接暴露给前端
        RouteResultVO result = new RouteResultVO();
        result.setDistanceKm(round(distanceKm, 2));
        result.setEstimatedHours(round(estimatedHours, 2));
        result.setEstimatedCost(round(estimatedCost, 2));
        result.setFromCache(false);

        // 5. 将路线数据持久化到MySQL
        //    只有「缓存未命中」这一次请求会落库：t_transport_route 记录的是真实发生过的计算，
        //    命中缓存的请求不再写重复记录，避免同一路线被反复插入
        TransportRoute route = new TransportRoute();
        // 地址为空时用「起点(经度,纬度)」兜底，保证该列非空、前端列表可直接展示
        route.setOriginAddr(query.getOriginAddr() != null ? query.getOriginAddr() :
                String.format("起点(%.4f,%.4f)", query.getOriginLng(), query.getOriginLat()));
        route.setOriginLng(query.getOriginLng());
        route.setOriginLat(query.getOriginLat());
        route.setDestAddr(query.getDestAddr() != null ? query.getDestAddr() :
                String.format("终点(%.4f,%.4f)", query.getDestLng(), query.getDestLat()));
        route.setDestLng(query.getDestLng());
        route.setDestLat(query.getDestLat());
        route.setDistanceKm(BigDecimal.valueOf(round(distanceKm, 2)));
        route.setEstimatedHours(BigDecimal.valueOf(round(estimatedHours, 2)));
        // 明细列冗余保存一份完整结果 JSON，便于事后溯源「当时的距离/成本是怎么算出来的」
        route.setRouteDetail(JSONUtil.toJsonStr(result));
        // 插入时 createTime/updateTime/createdBy 等字段由 MetaObjectHandler 自动填充
        routeMapper.insert(route);

        // 6. ★ 写入Redis缓存（TTL 24小时）
        //    TTL 到期后自动失效，避免坐标口径或成本单价调整后长期返回旧数据
        //    注意：本方法没有事务，此处若 Redis 写入失败，上面已插入的记录不会回滚
        redisTemplate.opsForValue().set(cacheKey, JSONUtil.toJsonStr(result),
                ROUTE_CACHE_TTL_HOURS, TimeUnit.HOURS);
        log.info("运输路线已写入Redis缓存: {}", cacheKey);

        return result;
    }

    /**
     * 根据订单ID计算运输路线
     * <p>
     * 自动从订单关联数据中提取起终点：
     * <ul>
     *   <li>起点：固废存放位置的经纬度坐标</li>
     *   <li>终点：处置企业地址的经纬度坐标</li>
     * </ul>
     * 计算完成后将路线信息（距离、成本）回填到订单记录中。
     * <p>
     * <b>注意</b>：
     * <ul>
     *   <li>本方法是内部直接 {@code new RouteQueryDTO()}，<b>不会</b>触发 Bean Validation；
     *       因此订单/固废/企业是否存在、经纬度是否齐全，都由本方法自己显式校验，
     *       缺条件时抛 {@link BusinessException}(400) 并给出可行动的原因。</li>
     *   <li>回填使用 {@code updateById} 整体更新订单，会一并刷新订单的 {@code updateTime}
     *       与 {@code updatedBy} 审计字段，属于预期行为。</li>
     *   <li>订单不存在时抛 {@link BusinessException}(404) —— 调用方能据此区分
     *       「订单不存在」与「系统故障」，不会再被兜底处理器统一转成 500。</li>
     * </ul>
     *
     * @param orderId 处置订单ID
     * @return 路线计算结果
     * @throws BusinessException 订单不存在(404)，或固废/处置企业不存在、缺少经纬度坐标(400)
     */
    @Override
    public RouteResultVO calculateRouteByOrder(Long orderId) {
        // 订单是起终点坐标的唯一来源，不存在则无法继续
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }

        // ★ 下面这些校验是从「抛空指针 → 500 服务器内部错误」改过来的。
        //   原先坐标缺失时 query 的经纬度保持 null，一路带到 Haversine 公式里才 NPE，
        //   被兜底处理器统一包装成 500「服务器内部错误，请联系管理员」——
        //   用户看到的是一句无法行动的提示，排查方向也被完全带偏。
        //   2026-09-26 实测：处置企业「北京处理集团」与其固废「钢渣」都没有经纬度，
        //   而前端全项目<b>没有任何录入经纬度的输入框</b> —— 这是必然踩到的路径，不是边界情况。
        //   现在改为明确告知缺什么，HTTP 仍是 200、业务码 400（业务异常的既定返回方式）。
        WasteInfo waste = wasteInfoMapper.selectById(order.getWasteId());
        if (waste == null) {
            throw new BusinessException(400,
                    "该订单关联的固废信息不存在（wasteId=" + order.getWasteId() + "），无法计算运输路线");
        }

        DisposerEnterprise disposer = disposerMapper.selectById(order.getDisposerId());
        if (disposer == null) {
            throw new BusinessException(400,
                    "该订单关联的处置企业不存在（disposerId=" + order.getDisposerId() + "），无法计算运输路线");
        }

        // 起点坐标的三级降级：固废自身坐标 → 产生企业坐标 → 产生企业所在城市的中心点。
        // 后两级是为**老数据**准备的：坐标推导是 2026-09-26 才补进保存流程的，
        // 在此之前创建的企业/固废坐标恒为 NULL，用户不该为了算一次路线而被迫回去重存资料。
        // ⚠️ 城市中心点只是量级估算，同城两端会得出 0 公里 —— 不要把它当成真实里程。
        BigDecimal originLng = waste.getLongitude();
        BigDecimal originLat = waste.getLatitude();
        if (originLng == null || originLat == null) {
            ProducerEnterprise producer = producerMapper.selectById(order.getProducerId());
            if (producer != null) {
                originLng = producer.getLongitude();
                originLat = producer.getLatitude();
                if (originLng == null || originLat == null) {
                    CityGeoEnum geo = CityGeoEnum.resolve(producer.getCity());
                    if (geo != null) {
                        originLng = geo.getLongitude();
                        originLat = geo.getLatitude();
                        log.info("固废 {} 与其产生企业均无坐标，起点按城市中心点估算: {}", waste.getId(), producer.getCity());
                    }
                }
            }
        }
        if (originLng == null || originLat == null) {
            throw new BusinessException(400, "固废的存放位置缺少经纬度坐标，无法计算运输路线");
        }

        // 终点坐标的两级降级：处置企业坐标 → 其所在城市中心点
        BigDecimal destLng = disposer.getLongitude();
        BigDecimal destLat = disposer.getLatitude();
        if (destLng == null || destLat == null) {
            CityGeoEnum geo = CityGeoEnum.resolve(disposer.getCity());
            if (geo != null) {
                destLng = geo.getLongitude();
                destLat = geo.getLatitude();
                log.info("处置企业 {} 无坐标，终点按城市中心点估算: {}", disposer.getId(), disposer.getCity());
            }
        }
        if (destLng == null || destLat == null) {
            throw new BusinessException(400, "处置企业的地址缺少经纬度坐标，无法计算运输路线");
        }

        RouteQueryDTO query = new RouteQueryDTO();
        // 起点：固废的存放坐标（上面已保证非空）
        query.setOriginLng(originLng);
        query.setOriginLat(originLat);
        query.setOriginAddr(waste.getStorageAddress());
        // 终点：处置企业的地址坐标（上面已保证非空）
        query.setDestLng(destLng);
        query.setDestLat(destLat);
        query.setDestAddr(disposer.getAddress());

        // 复用统一的路线计算方法：这里同样会走 Redis 缓存优先的逻辑
        RouteResultVO result = calculateRoute(query);

        // 回填订单的运输信息
        // 结果 JSON 连同两个冗余汇总字段一起写回订单，使订单列表页无需再关联运输表即可展示运费
        order.setTransportRoute(JSONUtil.toJsonStr(result));
        order.setEstimatedDistance(BigDecimal.valueOf(result.getDistanceKm()));
        order.setEstimatedCost(BigDecimal.valueOf(result.getEstimatedCost()));
        orderMapper.updateById(order);

        return result;
    }

    /**
     * 按指定小数位数对 double 做四舍五入。
     * <p>
     * 内部借助 {@link BigDecimal} 而不是 {@code Math.round(value * 100) / 100.0}，
     * 是为了规避二进制浮点误差 —— 后者会把 1.005 这类值舍成 1.00。
     *
     * @param value  待处理的数值，允许为负数
     * @param places 保留的小数位数，正常调用为 2（传负数不会抛异常，而是按十位/百位取整）
     * @return 四舍五入后的数值；返回类型仍是 double，调用方若需精确比较请改用 BigDecimal
     * @throws NumberFormatException 当 value 为 NaN 或无穷大 —— {@link BigDecimal#valueOf(double)}
     *         无法表示这两个特殊值
     */
    private double round(double value, int places) {
        return BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).doubleValue();
    }
}
