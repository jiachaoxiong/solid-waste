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
 * <p>
 * <b>关键设计取舍</b>
 * <ul>
 *   <li>城市数据<b>硬编码</b>在枚举中而不落库：京津冀区划相对稳定、总量有限，
 *       硬编码可避免每次筛选都查一次字典表，也便于前端一次性拉取。代价是区划调整需要改代码发版。</li>
 *   <li>{@code cities} 由 {@code Arrays.asList} 构造，是<b>固定长度但元素可改</b>的列表
 *       （不是不可变集合）—— 外部代码若执行 {@code set()} 会污染这个静态常量，
 *       请只读取、不要修改；需要新集合时自行拷贝。</li>
 *   <li>三条枚举常量在类加载时一次性完成初始化，之后全部只读，天然线程安全。</li>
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

    /**
     * 枚举构造器 —— 由 JVM 在类加载时按常量声明顺序调用，业务代码无法手动触发。
     *
     * @param name     省份简称，如"北京"
     * @param fullName 省份全称，如"北京市"
     * @param cities   下辖城市（区县）列表，初始化后应视为只读
     */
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
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>{@code cityName} <b>不能为 null</b>：{@code String#contains(null)} 会抛
     *       {@link NullPointerException}。调用前请先判空（如 {@code StringUtils.hasText}）。</li>
     *   <li>因为是"包含即命中"，同一名称可能匹配到多个省份（如"河北区"属天津，
     *       但它包含"河北"），命中结果取决于枚举声明顺序，<b>首个</b>匹配者胜出，
     *       因此传入的应当是足够精确的区县名，不要传"河北"这类同时是省份名的短词。</li>
     *   <li>复杂度为 O(省份数 × 城市数)，数据量小可忽略；若未来扩展到全国区划，
     *       应改为预建 Map 索引，避免每次筛选都做全量字符串匹配。</li>
     * </ul>
     *
     * @param cityName 城市名或区县名，不可为 null
     * @return 所属省份简称（北京/天津/河北），未找到返回 null
     */
    public static String getProvinceByCity(String cityName) {
        for (RegionEnum region : values()) {
            // 双向模糊匹配，兼容简称和全称
            // 例："北京市朝阳区" 包含 "朝阳区" 命中；"朝阳区" 也包含列表项 "朝阳区" 命中
            if (region.getCities().stream().anyMatch(c -> c.contains(cityName) || cityName.contains(c))) {
                return region.getName();
            }
        }
        // 遍历结束仍未命中，说明该城市不在京津冀范围内
        return null;
    }
}
