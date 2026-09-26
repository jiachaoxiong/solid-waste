package com.solidwaste.common.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CityGeoEnum 单元测试 —— 城市坐标表的解析规则与数据自检
 * <p>
 * 这张表的每一个取值都会被写进企业/固废的 {@code longitude}/{@code latitude}，
 * 而运输路线正是拿这两个值算距离，所以除了"能解析"之外，本测试还额外做**数据体检**：
 * 坐标必须落在京津冀范围内、城市名必须带"市"后缀、省份取值必须与统计口径一致
 * —— 抄错一位数字（比如把经度写成纬度）不会报错，只会让距离离谱，只能靠断言拦住。
 *
 * @author solid-waste
 */
@DisplayName("城市坐标表 CityGeoEnum")
class CityGeoEnumTest {

    @Nested
    @DisplayName("按城市名解析")
    class Resolve {

        @Test
        @DisplayName("完整城市名：北京市")
        void shouldResolveFullCityName() {
            CityGeoEnum geo = CityGeoEnum.resolve("北京市");
            assertThat(geo).isEqualTo(CityGeoEnum.BEIJING);
            assertThat(geo.getProvinceName()).isEqualTo("北京");
        }

        @Test
        @DisplayName("省略“市”后缀也能解析：石家庄 → 石家庄市")
        void shouldResolveWithoutCitySuffix() {
            assertThat(CityGeoEnum.resolve("石家庄")).isEqualTo(CityGeoEnum.SHIJIAZHUANG);
        }

        @Test
        @DisplayName("容忍首尾空格")
        void shouldTrimInput() {
            assertThat(CityGeoEnum.resolve("  唐山市 ")).isEqualTo(CityGeoEnum.TANGSHAN);
        }

        @Test
        @DisplayName("区县名回退到所属直辖市：东城区 → 北京市")
        void shouldFallbackToMunicipalityForDistrict() {
            // RegionEnum 里北京/天津的下辖"城市"其实是区名，表单如果传来区名也要能兜住
            assertThat(CityGeoEnum.resolve("东城区")).isEqualTo(CityGeoEnum.BEIJING);
            assertThat(CityGeoEnum.resolve("滨海新区")).isEqualTo(CityGeoEnum.TIANJIN);
        }

        @Test
        @DisplayName("null / 空白 / 京津冀以外的城市 → 返回 null，由调用方决定怎么办")
        void shouldReturnNullForUnknown() {
            assertThat(CityGeoEnum.resolve(null)).isNull();
            assertThat(CityGeoEnum.resolve("   ")).isNull();
            // 本系统只覆盖京津冀，上海查不到是**预期行为**，不应抛异常
            assertThat(CityGeoEnum.resolve("上海市")).isNull();
        }

        @Test
        @DisplayName("provinceOf 返回省份简称（与统计模块的取值一致）")
        void shouldReturnProvinceName() {
            assertThat(CityGeoEnum.provinceOf("保定市")).isEqualTo("河北");
            assertThat(CityGeoEnum.provinceOf("天津市")).isEqualTo("天津");
            assertThat(CityGeoEnum.provinceOf("上海市")).isNull();
        }
    }

    @Nested
    @DisplayName("数据自检（防抄错数字）")
    class DataSanity {

        @Test
        @DisplayName("每个城市都能被自己的名字解析出来（防漏项/防名字不匹配）")
        void everyCityResolvesByItsOwnName() {
            for (CityGeoEnum item : CityGeoEnum.values()) {
                assertThat(CityGeoEnum.resolve(item.getCityName()))
                        .as("城市 %s 应该能被自身名字解析", item.getCityName())
                        .isEqualTo(item);
            }
        }

        @Test
        @DisplayName("城市名与前端下拉框一致：13 个、都以“市”结尾")
        void cityNamesMatchFrontendList() {
            // 前端 4 处硬编码的列表都是这 13 个（北京市、天津市 + 河北 11 市），
            // 数量或命名一旦对不上，"按城市带出坐标"就会静默失效
            assertThat(CityGeoEnum.values()).hasSize(13);
            for (CityGeoEnum item : CityGeoEnum.values()) {
                assertThat(item.getCityName()).endsWith("市");
            }
        }

        @Test
        @DisplayName("省份取值只能是统计模块硬编码的那三个")
        void provinceNamesMatchStatistics() {
            for (CityGeoEnum item : CityGeoEnum.values()) {
                assertThat(item.getProvinceName()).isIn("北京", "天津", "河北");
            }
        }

        @Test
        @DisplayName("坐标必须落在京津冀范围内（防经纬度写反、防抄错一位）")
        void coordinatesAreWithinJingJinJi() {
            for (CityGeoEnum item : CityGeoEnum.values()) {
                assertThat(item.getLongitude())
                        .as("%s 的经度", item.getCityName())
                        .isBetween(new BigDecimal("113"), new BigDecimal("120"));
                assertThat(item.getLatitude())
                        .as("%s 的纬度", item.getCityName())
                        .isBetween(new BigDecimal("36"), new BigDecimal("42"));
            }
        }
    }
}
