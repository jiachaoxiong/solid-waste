package com.gkzy.solidwaste.common.util;

/**
 * 地理坐标计算工具类
 * 使用 Haversine 公式计算两点间距离
 */
public class GeoUtil {

    /** 地球半径(公里) */
    private static final double EARTH_RADIUS_KM = 6371.0;

    /**
     * 计算两点间距离（Haversine公式）
     * @param lng1 起点经度
     * @param lat1 起点纬度
     * @param lng2 终点经度
     * @param lat2 终点纬度
     * @return 距离(公里)
     */
    public static double calculateDistance(double lng1, double lat1, double lng2, double lat2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    /**
     * 估算运输时间
     * @param distanceKm 距离(公里)
     * @param avgSpeedKmh 平均速度(公里/小时)，默认60
     * @return 预估时间(小时)
     */
    public static double estimateTime(double distanceKm, double avgSpeedKmh) {
        if (avgSpeedKmh <= 0) avgSpeedKmh = 60;
        return distanceKm / avgSpeedKmh;
    }

    /**
     * 估算运输成本
     * @param distanceKm 距离(公里)
     * @param costPerKm 每公里成本(元)，默认8元
     * @return 预估成本(元)
     */
    public static double estimateCost(double distanceKm, double costPerKm) {
        if (costPerKm <= 0) costPerKm = 8.0;
        return distanceKm * costPerKm;
    }
}
