package com.solidwaste.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DesensitizeUtil 单元测试 —— 锁住「公开接口不得泄露完整手机号」这条安全语义
 * <p>
 * 背景：修复前 {@code /api/public/enterprise/{type}/{id}}、
 * {@code /api/public/waste/list}、{@code /api/public/waste/{id}} 三个匿名接口
 * <b>原样</b>返回企业联系人手机号，脚本遍历 id 即可批量爬取全站企业联系方式。
 * <p>
 * 本测试重点覆盖「格式非法时整串掩码」—— 这是最容易写错的一处：
 * 对一个带区号的固话做「前 3 后 4」会掩错位置、反而泄露更多位数。
 *
 * @author solid-waste
 */
@DisplayName("脱敏工具 DesensitizeUtil")
class DesensitizeUtilTest {

    @Test
    @DisplayName("标准 11 位手机号应掩码为「前 3 后 4」")
    void shouldMaskStandardMobile() {
        assertThat(DesensitizeUtil.maskPhone("13800138000")).isEqualTo("138****8000");
        assertThat(DesensitizeUtil.maskPhone("19912345678")).isEqualTo("199****5678");
    }

    @Test
    @DisplayName("掩码后不得出现连续 4 位以上的原数字（否则等于没脱敏）")
    void maskedResultMustNotLeakMiddleDigits() {
        String original = "13812345678";
        String masked = DesensitizeUtil.maskPhone(original);

        // 中间 4 位必须被替换
        assertThat(masked).doesNotContain("1234");
        // 首尾各保留 3 / 4 位，总长度不变（前端不需要做长度适配）
        assertThat(masked).hasSameSizeAs(original);
        assertThat(masked.substring(0, 3)).isEqualTo("138");
        assertThat(masked.substring(7)).isEqualTo("5678");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("null 与空串必须原样返回 —— 不制造看起来像有值的假数据")
    void shouldKeepNullAndEmptyAsIs(String phone) {
        assertThat(DesensitizeUtil.maskPhone(phone)).isEqualTo(phone);
    }

    @ParameterizedTest
    @CsvSource({
            "1380013800",        // 10 位：长度不符
            "138001380001",      // 12 位：长度不符
            "138-0013-8000",     // 带连字符
            "138 0013 8000",     // 带空格
            "010-88886666",      // 固话带区号
            "88886666",          // 8 位固话
            "+8613800138000",    // 带国际区号
            "1380013800a",       // 含字母
            "abcdefghijk",       // 全字母
    })
    @DisplayName("格式非法时必须整串掩码 —— 部分掩码会掩错位置、泄露更多")
    void shouldFullyMaskMalformedPhone(String phone) {
        String masked = DesensitizeUtil.maskPhone(phone);

        assertThat(masked).isEqualTo("***********");
        // 整串掩码不得包含任何原字符
        for (char c : phone.toCharArray()) {
            if (Character.isDigit(c)) {
                assertThat(masked).doesNotContain(String.valueOf(c));
            }
        }
    }

    @Test
    @DisplayName("全角数字必须整串掩码（Character.isDigit 对全角返回 true 的坑）")
    void shouldFullyMaskFullWidthDigits() {
        // 全角数字 Character.isDigit 为 true 且长度恰好 11 位 —— 若用 isDigit 判断，
        // 会走「前 3 后 4」分支，掩码后仍留下 7 位原字符，脱敏强度不足。
        String fullWidth = "１３８００１３８０００";
        assertThat(fullWidth).hasSize(11);

        assertThat(DesensitizeUtil.maskPhone(fullWidth)).isEqualTo("***********");
    }

    @Test
    @DisplayName("同一号码多次调用结果必须稳定（无随机性，便于前端比对）")
    void shouldBeDeterministic() {
        String first = DesensitizeUtil.maskPhone("13800138000");
        for (int i = 0; i < 10; i++) {
            assertThat(DesensitizeUtil.maskPhone("13800138000")).isEqualTo(first);
        }
    }
}
