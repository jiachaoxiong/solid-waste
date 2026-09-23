package com.solidwaste.common.util;

/**
 * 地理坐标计算工具类 —— 提供距离计算、运输时间估算、运输成本估算等功能
 * <p>
 * 核心算法：
 * <ul>
 *   <li>距离计算：使用 Haversine（半正矢）公式，适用于地球表面两点间的球面距离计算</li>
 *   <li>运输时间估算：距离 / 平均速度</li>
 *   <li>运输成本估算：距离 x 每公里成本</li>
 * </ul>
 * <p>
 * 在固废管理系统中用于：
 * <ul>
 *   <li>匹配距离最近的处置企业</li>
 *   <li>运输方案的时间和成本预估</li>
 *   <li>智能推荐算法中的距离因子计算</li>
 * </ul>
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>所有方法均为 {@code static} 且<b>不持有任何状态</b>，可安全并发调用。</li>
 *   <li>输入输出统一使用<b>公里 / 小时 / 元</b>，调用方不要混入米、分钟等单位。</li>
 *   <li>经纬度按 <b>WGS-84</b>（GPS 原始坐标）计算。国内地图厂商返回的是加密坐标
 *       —— 高德/腾讯为 <b>GCJ-02</b>，百度为 <b>BD-09</b> —— 直接传入会有数百米级偏差，
 *       需要先做坐标转换；反之，本方法的结果也不可直接用于这些地图上打点。</li>
 *   <li>计算结果是<b>球面直线距离</b>，不含道路绕行系数；实际运输里程通常是它的 1.2~1.4 倍，
 *       用于报价或时效承诺时应留出余量，不要当作精确导航里程。</li>
 *   <li>本类未声明私有构造器（历史遗留），理论上可被实例化，但没有任何实例成员，
 *       请一律以 {@code GeoUtil.xxx(...)} 的静态方式调用。</li>
 * </ul>
 *
 * @author solid-waste
 */
public class GeoUtil {

    /**
     * 地球平均半径（公里） —— WGS-84 坐标系采用值
     */
    private static final double EARTH_RADIUS_KM = 6371.0;

    /**
     * 默认平均运输速度（公里/小时）
     */
    private static final double DEFAULT_SPEED_KMH = 60.0;

    /**
     * 默认每公里运输成本（元）
     */
    private static final double DEFAULT_COST_PER_KM = 8.0;

    /**
     * 使用 Haversine（半正矢）公式计算地球表面两点间的球面距离
     * <p>
     * 公式说明：
     * <pre>
     * a = sin²(Δlat/2) + cos(lat1) * cos(lat2) * sin²(Δlng/2)
     * c = 2 * atan2(√a, √(1−a))
     * d = R * c
     * </pre>
     * 其中 R 为地球半径，d 为两点间的最短球面距离
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>参数为原始类型 {@code double}，无法用 null 表达"坐标缺失"。企业在库中未填经纬度时
     *       通常存为 0，此时会被当作真实坐标（几内亚湾）参与计算，得到上万公里的结果 ——
     *       调用方需先判断经纬度是否有效（非 0、在合法范围内）。</li>
     *   <li>Haversine 在小距离下数值仍稳定（无 {@code acos} 的精度塌陷问题），
     *       但结果精度约为米级，不适合亚米级定位场景。</li>
     *   <li>同样的坐标点返回 0；未做参数范围校验，传入越界值不会抛异常，只会得到无意义的结果。</li>
     * </ul>
     *
     * @param lng1 起点经度（-180 到 180）
     * @param lat1 起点纬度（-90 到 90）
     * @param lng2 终点经度（-180 到 180）
     * @param lat2 终点纬度（-90 到 90）
     * @return 两点间距离（公里），同点时为 0；不会返回负数，也不会抛异常
     */
    public static double calculateDistance(double lng1, double lat1, double lng2, double lat2) {
        // 将经纬度差值转换为弧度
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);

        // Haversine 公式核心计算
        // a 为中间量：等于两点的单位向量夹角一半的正弦平方，取值 [0,1]
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        // 用 atan2(√a, √(1−a)) 而非 acos：当 a 因浮点误差略微大于 1 时 acos 会得到 NaN
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

        // 乘以地球半径得到实际距离
        return EARTH_RADIUS_KM * c;
    }

    /**
     * 根据距离和平均速度估算运输时间
     * <p>
     * <b>注意</b>：入参非法（{@code avgSpeedKmh <= 0}）时<b>静默</b>改用默认速度 60km/h，
     * 不会抛异常也不会提示，因此调用方无法区分"用了传入速度"还是"用了默认速度"。
     * 结果为纯数学除法，<b>不含装卸、排队、过磅等固定耗时</b>，业务上如需展示应自行加上。
     *
     * @param distanceKm  运输距离（公里），由 {@link #calculateDistance} 得到；负值会返回负时间
     * @param avgSpeedKmh 平均运输速度（公里/小时），小于等于 0 时使用默认值 60
     * @return 预估运输时间（小时），保留完整浮点精度，展示前请自行四舍五入
     */
    public static double estimateTime(double distanceKm, double avgSpeedKmh) {
        // 兜底：速度为 0 或负数会导致除零/负时间，统一回落到默认速度
        if (avgSpeedKmh <= 0) avgSpeedKmh = DEFAULT_SPEED_KMH;
        return distanceKm / avgSpeedKmh;
    }

    /**
     * 根据距离和每公里成本估算运输费用
     * <p>
     * <b>注意</b>：这是<b>线性</b>估算，未考虑整车起步价、车型差异、高速费与返程空驶，
     * 只适合列表页展示量级参考；用于正式报价时请以人工核算为准。
     * 同样地，{@code costPerKm <= 0} 会静默改用默认值 8 元/公里。
     *
     * @param distanceKm 运输距离（公里），负值会返回负成本
     * @param costPerKm  每公里运输成本（元），小于等于 0 时使用默认值 8
     * @return 预估运输成本（元），单位为元，未做取整
     */
    public static double estimateCost(double distanceKm, double costPerKm) {
        // 兜底：单价为 0 或负数会让成本失去意义，统一回落到默认单价
        if (costPerKm <= 0) costPerKm = DEFAULT_COST_PER_KM;
        return distanceKm * costPerKm;
    }
}
