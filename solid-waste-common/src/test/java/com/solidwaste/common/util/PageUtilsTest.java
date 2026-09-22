package com.solidwaste.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分页参数归一化工具 PageUtils 单元测试
 * <p>
 * 重点是 size 上限截断：这是防止 size=100000 拖垮数据库与应用内存的关键防线。
 */
@DisplayName("分页参数归一化工具 PageUtils 单元测试")
class PageUtilsTest {

    // ===== 页码 =====

    @Test
    @DisplayName("页码为 null → 默认第 1 页")
    void shouldDefaultPageWhenNull() {
        assertThat(PageUtils.normalizePage(null)).isEqualTo(PageUtils.DEFAULT_PAGE);
    }

    @Test
    @DisplayName("页码小于 1 → 默认第 1 页")
    void shouldDefaultPageWhenNonPositive() {
        assertThat(PageUtils.normalizePage(0)).isEqualTo(PageUtils.DEFAULT_PAGE);
        assertThat(PageUtils.normalizePage(-5)).isEqualTo(PageUtils.DEFAULT_PAGE);
    }

    @Test
    @DisplayName("合法页码 → 原样返回")
    void shouldKeepValidPage() {
        assertThat(PageUtils.normalizePage(7)).isEqualTo(7);
    }

    // ===== 每页条数 =====

    @Test
    @DisplayName("size 为 null → 默认 10")
    void shouldDefaultSizeWhenNull() {
        assertThat(PageUtils.normalizeSize(null)).isEqualTo(PageUtils.DEFAULT_SIZE);
    }

    @Test
    @DisplayName("size 小于 1 → 默认 10")
    void shouldDefaultSizeWhenNonPositive() {
        assertThat(PageUtils.normalizeSize(0)).isEqualTo(PageUtils.DEFAULT_SIZE);
        assertThat(PageUtils.normalizeSize(-1)).isEqualTo(PageUtils.DEFAULT_SIZE);
    }

    @Test
    @DisplayName("size 超过上限 → 截断为 100（而非报错）")
    void shouldClampSizeToMax() {
        assertThat(PageUtils.normalizeSize(PageUtils.MAX_SIZE + 1)).isEqualTo(PageUtils.MAX_SIZE);
        assertThat(PageUtils.normalizeSize(100000)).isEqualTo(PageUtils.MAX_SIZE);
    }

    @Test
    @DisplayName("size 恰好等于上限 → 保持不变")
    void shouldKeepSizeAtBoundary() {
        assertThat(PageUtils.normalizeSize(PageUtils.MAX_SIZE)).isEqualTo(PageUtils.MAX_SIZE);
    }

    @Test
    @DisplayName("合法 size → 原样返回")
    void shouldKeepValidSize() {
        assertThat(PageUtils.normalizeSize(20)).isEqualTo(20);
    }
}
