package com.gkzy.solidwaste.common.enums;

import lombok.Getter;
import java.util.Arrays;
import java.util.List;

/**
 * 京津冀地区枚举
 */
@Getter
public enum RegionEnum {

    BEIJING("北京", "北京市", Arrays.asList("东城区","西城区","朝阳区","丰台区","石景山区","海淀区","顺义区","通州区","大兴区","房山区","门头沟区","昌平区","平谷区","密云区","怀柔区","延庆区")),
    TIANJIN("天津", "天津市", Arrays.asList("和平区","河东区","河西区","南开区","河北区","红桥区","东丽区","西青区","津南区","北辰区","武清区","宝坻区","滨海新区","宁河区","静海区","蓟州区")),
    HEBEI("河北", "河北省", Arrays.asList("石家庄市","唐山市","秦皇岛市","邯郸市","邢台市","保定市","张家口市","承德市","沧州市","廊坊市","衡水市"));

    private final String name;
    private final String fullName;
    private final List<String> cities;

    RegionEnum(String name, String fullName, List<String> cities) {
        this.name = name;
        this.fullName = fullName;
        this.cities = cities;
    }

    /** 根据城市名查找所属省份 */
    public static String getProvinceByCity(String cityName) {
        for (RegionEnum region : values()) {
            if (region.getCities().stream().anyMatch(c -> c.contains(cityName) || cityName.contains(c))) {
                return region.getName();
            }
        }
        return null;
    }
}
