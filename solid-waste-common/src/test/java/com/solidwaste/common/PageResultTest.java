package com.solidwaste.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分页结果 PageResult 单元测试 —— 验证分页对象的构建和字段正确性
 *
 * @author solid-waste
 */
@DisplayName("分页结果 PageResult 单元测试")
class PageResultTest {

    @Test
    @DisplayName("of 方法应正确设置分页元信息和数据列表")
    void of_ShouldSetAllFields() {
        List<String> records = Arrays.asList("记录1", "记录2", "记录3");

        PageResult<String> result = PageResult.of(100, 1, 10, records);

        assertThat(result.getTotal()).isEqualTo(100);
        assertThat(result.getPage()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(10);
        assertThat(result.getRecords()).containsExactly("记录1", "记录2", "记录3");
    }

    @Test
    @DisplayName("空结果列表时 of 方法应正常工作")
    void of_WithEmptyList_ShouldWork() {
        List<String> records = Collections.emptyList();

        PageResult<String> result = PageResult.of(0, 1, 10, records);

        assertThat(result.getTotal()).isEqualTo(0);
        assertThat(result.getPage()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(10);
        assertThat(result.getRecords()).isEmpty();
    }

    @Test
    @DisplayName("大数据量分页时字段应正确计算")
    void of_WithLargeDataSet_ShouldCalculateCorrectly() {
        List<Integer> records = Arrays.asList(1, 2, 3, 4, 5);

        PageResult<Integer> result = PageResult.of(9999, 50, 5, records);

        assertThat(result.getTotal()).isEqualTo(9999);
        assertThat(result.getPage()).isEqualTo(50);
        assertThat(result.getSize()).isEqualTo(5);
        assertThat(result.getRecords()).hasSize(5);
    }

    @Test
    @DisplayName("泛型支持不同类型的数据列表")
    void genericType_ShouldSupportDifferentTypes() {
        // 测试 Integer 类型
        PageResult<Integer> intResult = PageResult.of(10, 1, 10, Arrays.asList(1, 2));
        assertThat(intResult.getRecords().get(0)).isInstanceOf(Integer.class);

        // 测试 String 类型
        PageResult<String> strResult = PageResult.of(10, 1, 10, Arrays.asList("a", "b"));
        assertThat(strResult.getRecords().get(0)).isInstanceOf(String.class);
    }
}
