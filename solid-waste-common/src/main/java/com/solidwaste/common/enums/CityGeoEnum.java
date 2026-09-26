package com.solidwaste.common.enums;

import lombok.Getter;

import java.math.BigDecimal;

/**
 * 京津冀城市坐标表 —— 按「所在城市」推导经纬度的<b>唯一来源</b>
 * <p>
 * <b>为什么需要它</b>：企业与固废两张表都有 {@code longitude} / {@code latitude}，
 * 但前端<b>没有任何录入经纬度的输入框</b>（表单只填「所在城市」/「存放地址」），
 * 于是凡是通过界面自助注册的数据坐标恒为 NULL。而运输路线
 * （{@code RouteServiceImpl#calculateRouteByOrder}）必须要有坐标才能算距离 ——
 * 实际后果是该功能对自建数据<b>必然报 500</b>（2026-09-26 实测）。
 * 本枚举把「城市 → 一个代表性坐标」这件事集中到一处，由服务层在保存时补齐默认值。
 * <p>
 * <b>精度声明（很重要）</b>：这里的坐标是<b>城市中心点</b>，不是具体厂址。
 * 因此：
 * <ul>
 *   <li>它只适合"量级估算"，与 {@link com.solidwaste.common.util.GeoUtil} 的口径一致，
 *       不可作为结算依据。</li>
 *   <li><b>同城的两端会解析到同一个点，距离算出来是 0 公里</b>。
 *       想要有意义的同城里程，必须提供更精确的坐标（表单手填 / 地图选点 / 区级坐标表）。
 *       页面已对此给出提示，不要再往本表里"加偏移量"制造假精度。</li>
 *   <li>它<b>永远不能覆盖已有坐标</b>：调用方必须先判断"原本有没有值"，
 *       否则种子数据里更精确的坐标会被降级成城市中心点。</li>
 * </ul>
 * <p>
 * <b>取值约定</b>
 * <ul>
 *   <li>{@code cityName} 与前端下拉框、库中 {@code city} 列<b>完全一致</b>（带"市"后缀）。</li>
 *   <li>{@code provinceName} 与 {@link RegionEnum#getName()} 及统计模块里硬编码的
 *       {@code {"北京","天津","河北"}} 保持一致（<b>不带</b>"市/省"后缀）——
 *       统计是按省份<b>等值匹配</b>的，多一个后缀就会漏算。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Getter
public enum CityGeoEnum {

    /** 北京 */
    BEIJING("北京市", "北京", "116.4074", "39.9042"),
    /** 天津 */
    TIANJIN("天津市", "天津", "117.1901", "39.1252"),
    /** 河北 —— 石家庄 */
    SHIJIAZHUANG("石家庄市", "河北", "114.5149", "38.0428"),
    /** 河北 —— 唐山 */
    TANGSHAN("唐山市", "河北", "118.1802", "39.6309"),
    /** 河北 —— 秦皇岛 */
    QINHUANGDAO("秦皇岛市", "河北", "119.5996", "39.9354"),
    /** 河北 —— 邯郸 */
    HANDAN("邯郸市", "河北", "114.5391", "36.6256"),
    /** 河北 —— 邢台 */
    XINGTAI("邢台市", "河北", "114.5048", "37.0708"),
    /** 河北 —— 保定 */
    BAODING("保定市", "河北", "115.4646", "38.8739"),
    /** 河北 —— 张家口 */
    ZHANGJIAKOU("张家口市", "河北", "114.8875", "40.8244"),
    /** 河北 —— 承德 */
    CHENGDE("承德市", "河北", "117.9634", "40.9515"),
    /** 河北 —— 沧州 */
    CANGZHOU("沧州市", "河北", "116.8388", "38.3044"),
    /** 河北 —— 廊坊 */
    LANGFANG("廊坊市", "河北", "116.6835", "39.5379"),
    /** 河北 —— 衡水 */
    HENGSHUI("衡水市", "河北", "115.6705", "37.7389");

    /** 城市名 —— 与前端城市下拉框、库中 city 列一致（带"市"后缀） */
    private final String cityName;

    /** 所属省级行政区简称 —— 与统计模块的地区取值一致（不带"市/省"后缀） */
    private final String provinceName;

    /** 城市中心点经度 */
    private final BigDecimal longitude;

    /** 城市中心点纬度 */
    private final BigDecimal latitude;

    CityGeoEnum(String cityName, String provinceName, String longitude, String latitude) {
        this.cityName = cityName;
        this.provinceName = provinceName;
        this.longitude = new BigDecimal(longitude);
        this.latitude = new BigDecimal(latitude);
    }

    /**
     * 按城市名解析出坐标项
     * <p>
     * 依次尝试三级匹配，全部失败返回 {@code null}（由调用方决定是报错还是跳过）：
     * <ol>
     *   <li><b>完整城市名</b>：{@code 北京市} / {@code 石家庄市}</li>
     *   <li><b>去掉"市"后缀</b>：{@code 北京} / {@code 石家庄}</li>
     *   <li><b>区县名回退</b>：{@code 东城区} 这类只出现在 {@link RegionEnum} 里的名字，
     *       回退到它所属省份的中心点（北京/天津的"下辖城市"其实就是区）。</li>
     * </ol>
     * 第 3 级只对北京/天津有意义 —— 河北在 {@link RegionEnum} 里列的就是地级市，
     * 第 1、2 级必然已经命中。
     *
     * @param city 城市名，允许首尾空格；为 null/空白时返回 null
     * @return 命中的坐标项；无法识别时返回 null
     */
    public static CityGeoEnum resolve(String city) {
        if (city == null || city.isBlank()) {
            return null;
        }
        String key = city.trim();

        // 1) 完整城市名
        for (CityGeoEnum item : values()) {
            if (item.cityName.equals(key)) {
                return item;
            }
        }

        // 2) 去掉尾部"市"后再比一次（库里两种写法都可能出现）
        String bare = key.endsWith("市") ? key.substring(0, key.length() - 1) : key;
        for (CityGeoEnum item : values()) {
            if (item.cityName.equals(bare + "市")) {
                return item;
            }
        }

        // 3) 区县兜底：交给 RegionEnum 判断它属于哪个省，再用省级中心点
        for (RegionEnum region : RegionEnum.values()) {
            if (region.getCities().contains(key)) {
                return resolve(region.getName() + "市");
            }
        }

        return null;
    }

    /**
     * 按城市名反查省份简称
     *
     * @param city 城市名
     * @return 省份简称（北京/天津/河北）；无法识别时返回 null
     */
    public static String provinceOf(String city) {
        CityGeoEnum item = resolve(city);
        return item == null ? null : item.provinceName;
    }
}
