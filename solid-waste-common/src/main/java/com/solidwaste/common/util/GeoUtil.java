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
     *
     * @param lng1 起点经度（-180 到 180）
     * @param lat1 起点纬度（-90 到 90）
     * @param lng2 终点经度（-180 到 180）
     * @param lat2 终点纬度（-90 到 90）
     * @return 两点间距离（公里）
     */
    public static double calculateDistance(double lng1, double lat1, double lng2, double lat2) {
        // 将经纬度差值转换为弧度
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);

        // Haversine 公式核心计算
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

        // 乘以地球半径得到实际距离
        return EARTH_RADIUS_KM * c;
    }

    /**
     * 根据距离和平均速度估算运输时间
     *
     * @param distanceKm  运输距离（公里）
     * @param avgSpeedKmh 平均运输速度（公里/小时），小于等于 0 时使用默认值 60
     * @return 预估运输时间（小时）
     */
    public static double estimateTime(double distanceKm, double avgSpeedKmh) {
        if (avgSpeedKmh <= 0) avgSpeedKmh = DEFAULT_SPEED_KMH;
        return distanceKm / avgSpeedKmh;
    }

    /**
     * 根据距离和每公里成本估算运输费用
     *
     * @param distanceKm 运输距离（公里）
     * @param costPerKm  每公里运输成本（元），小于等于 0 时使用默认值 8
     * @return 预估运输成本（元）
     */
    public static double estimateCost(double distanceKm, double costPerKm) {
        if (costPerKm <= 0) costPerKm = DEFAULT_COST_PER_KM;
        return distanceKm * costPerKm;
    }
}
