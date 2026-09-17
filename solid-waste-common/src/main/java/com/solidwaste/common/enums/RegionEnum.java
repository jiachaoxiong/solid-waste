package com.solidwaste.common.enums;

import lombok.Getter;
import java.util.Arrays;
import java.util.List;

/**
 * 京津冀地区枚举 —— 维护北京、天津、河北三个省份及其下辖城市列表
 * <p>
 * 本系统聚焦京津冀区域固废管理，此枚举用于：
 * <ul>
 *   <li>前端地区选择器的数据源</li>
 *   <li>根据城市名反查所属省份</li>
 *   <li>固废产生地和处置地的地区筛选</li>
 * </ul>
 *
 * @author solid-waste
 */
@Getter
public enum RegionEnum {

    /** 北京 —— 下辖16个区 */
    BEIJING("北京", "北京市", Arrays.asList("东城区","西城区","朝阳区","丰台区","石景山区","海淀区","顺义区","通州区","大兴区","房山区","门头沟区","昌平区","平谷区","密云区","怀柔区","延庆区")),

    /** 天津 —— 下辖16个区 */
    TIANJIN("天津", "天津市", Arrays.asList("和平区","河东区","河西区","南开区","河北区","红桥区","东丽区","西青区","津南区","北辰区","武清区","宝坻区","滨海新区","宁河区","静海区","蓟州区")),

    /** 河北 —— 下辖11个地级市 */
    HEBEI("河北", "河北省", Arrays.asList("石家庄市","唐山市","秦皇岛市","邯郸市","邢台市","保定市","张家口市","承德市","沧州市","廊坊市","衡水市"));

    /**
     * 省份简称 —— 如"北京""天津""河北"
     */
    private final String name;

    /**
     * 省份全称 —— 如"北京市""天津市""河北省"
     */
    private final String fullName;

    /**
     * 下辖城市列表 —— 北京和天津为区，河北为地级市
     */
    private final List<String> cities;

    RegionEnum(String name, String fullName, List<String> cities) {
        this.name = name;
        this.fullName = fullName;
        this.cities = cities;
    }

    /**
     * 根据城市名（或区县名）查找所属省份
     * <p>
     * 使用双向模糊匹配（城市名包含列表项 或 列表项包含城市名），
     * 以兼容"朝阳区"和"北京市朝阳区"两种输入格式
     *
     * @param cityName 城市名或区县名
     * @return 所属省份简称（北京/天津/河北），未找到返回 null
     */
    public static String getProvinceByCity(String cityName) {
        for (RegionEnum region : values()) {
            // 双向模糊匹配，兼容简称和全称
            if (region.getCities().stream().anyMatch(c -> c.contains(cityName) || cityName.contains(c))) {
                return region.getName();
            }
        }
        return null;
    }
}
