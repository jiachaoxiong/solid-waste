package com.solidwaste.common.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OrderStatusEnum 状态机单元测试 —— 锁住「订单状态只能在合法路径上迁移」
 * <p>
 * 背景：修复前 Service 层<b>完全不校验</b>状态流转，注释里写明「约定由前端按 2→3→4→5
 * 的顺序提交，服务端不做兜底」。后果是：
 * <ul>
 *   <li>处置方可跳过「运输中/处置中」直接把订单标记为已完成；</li>
 *   <li>可以把已完成订单回退到任意状态；</li>
 *   <li>产废方可把<b>已取消</b>的订单置为已完成 —— 等于复活一笔已取消的交易；</li>
 *   <li>不存在的状态码（0、7、99）也能被写入。</li>
 * </ul>
 * 脏状态会直接污染统计口径（处置量、处置率、平均评分）。
 * <p>
 * 反事实验证：把 {@code ALLOWED_TRANSITIONS} 改成「全部允许」→ 本测试大面积失败。
 *
 * @author solid-waste
 */
@DisplayName("订单状态机 OrderStatusEnum")
class OrderStatusEnumTest {

    @Nested
    @DisplayName("合法迁移")
    class LegalTransitions {

        @ParameterizedTest
        @CsvSource({
                "PENDING,   CONFIRMED",   // 产废方确认方案
                "PENDING,   CANCELLED",   // 待确认阶段可取消
                "CONFIRMED, SHIPPING",    // 开始运输
                "SHIPPING,  DISPOSING",   // 到厂处置
                "DISPOSING, COMPLETED",   // 处置完毕
        })
        @DisplayName("正常业务路径上的逐级迁移应被允许")
        void shouldAllowForwardTransitions(OrderStatusEnum from, OrderStatusEnum to) {
            assertThat(from.canTransitionTo(to))
                    .as("%s → %s 应被允许", from, to)
                    .isTrue();
        }

        @Test
        @DisplayName("迁移表必须覆盖全部 6 个状态（漏配会让该状态变成「不可迁移」的死状态）")
        void everyStatusMustHaveTransitionRule() {
            for (OrderStatusEnum status : OrderStatusEnum.values()) {
                assertThat(status.allowedTargets())
                        .as("%s 必须有明确的迁移规则", status)
                        .isNotNull();
            }
        }
    }

    @Nested
    @DisplayName("非法迁移")
    class IllegalTransitions {

        @ParameterizedTest
        @CsvSource({
                "PENDING,   SHIPPING",    // 跳过「已确认」
                "PENDING,   DISPOSING",   // 跳两级
                "PENDING,   COMPLETED",   // 跳三级
                "CONFIRMED, DISPOSING",   // 跳过「运输中」
                "CONFIRMED, COMPLETED",   // 跳两级
                "SHIPPING,  COMPLETED",   // 跳过「处置中」
                "CONFIRMED, CANCELLED",   // 已确认后不可取消
                "SHIPPING,  CANCELLED",
                "DISPOSING, CANCELLED",
                // —— 状态回退 ——
                "CONFIRMED, PENDING",
                "SHIPPING,  CONFIRMED",
                "SHIPPING,  PENDING",
                "DISPOSING, SHIPPING",
                "DISPOSING, CONFIRMED",
                "COMPLETED, DISPOSING",
                "COMPLETED, SHIPPING",
                "COMPLETED, CONFIRMED",
                "COMPLETED, PENDING",
                "COMPLETED, CANCELLED",
                "CANCELLED, PENDING",     // 复活已取消订单
                "CANCELLED, CONFIRMED",
                "CANCELLED, SHIPPING",
                "CANCELLED, DISPOSING",
                "CANCELLED, COMPLETED",
        })
        @DisplayName("跳级、回退、复活已取消订单一律禁止")
        void shouldRejectIllegalTransitions(OrderStatusEnum from, OrderStatusEnum to) {
            assertThat(from.canTransitionTo(to))
                    .as("%s → %s 必须被拒绝", from, to)
                    .isFalse();
        }

        @ParameterizedTest
        @EnumSource(OrderStatusEnum.class)
        @DisplayName("任何状态都不允许迁移到自身（幂等应由业务层判断，不是状态机放行）")
        void shouldRejectSelfTransition(OrderStatusEnum status) {
            assertThat(status.canTransitionTo(status)).isFalse();
        }

        @ParameterizedTest
        @NullSource
        @DisplayName("目标状态为 null 时必须返回 false（不得 NPE）")
        void shouldRejectNullTarget(OrderStatusEnum ignored) {
            for (OrderStatusEnum status : OrderStatusEnum.values()) {
                assertThat(status.canTransitionTo(null)).isFalse();
            }
        }
    }

    @Nested
    @DisplayName("终态")
    class TerminalStates {

        @ParameterizedTest
        @EnumSource(value = OrderStatusEnum.class, names = {"COMPLETED", "CANCELLED"})
        @DisplayName("已完成与已取消是终态：没有任何允许的目标状态")
        void terminalStatesMustHaveNoTargets(OrderStatusEnum status) {
            assertThat(status.isTerminal()).isTrue();
            assertThat(status.allowedTargets()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = OrderStatusEnum.class, names = {"PENDING", "CONFIRMED", "SHIPPING", "DISPOSING"})
        @DisplayName("非终态必须至少有一个可迁移目标（否则订单会卡死）")
        void nonTerminalStatesMustHaveTargets(OrderStatusEnum status) {
            assertThat(status.isTerminal()).isFalse();
            assertThat(status.allowedTargets()).isNotEmpty();
        }
    }

    @Nested
    @DisplayName("状态码反查")
    class CodeLookup {

        @ParameterizedTest
        @CsvSource({"1, PENDING", "2, CONFIRMED", "3, SHIPPING", "4, DISPOSING", "5, COMPLETED", "6, CANCELLED"})
        @DisplayName("1~6 应能反查到对应枚举")
        void shouldResolveValidCodes(int code, OrderStatusEnum expected) {
            assertThat(OrderStatusEnum.fromCode(code)).contains(expected);
        }

        @ParameterizedTest
        @CsvSource({"0", "7", "99", "-1"})
        @DisplayName("枚举外的状态码应返回 empty（历史脏数据由此被识别）")
        void shouldReturnEmptyForUnknownCodes(int code) {
            assertThat(OrderStatusEnum.fromCode(code)).isEmpty();
        }

        @Test
        @DisplayName("code 为 null 时应返回 empty，不得 NPE")
        void shouldReturnEmptyForNull() {
            assertThat(OrderStatusEnum.fromCode(null)).isEmpty();
        }

        @Test
        @DisplayName("allowedTargets 返回的集合必须不可变（防止调用方改写迁移表）")
        void allowedTargetsMustBeImmutable() {
            assertThat(OrderStatusEnum.PENDING.allowedTargets())
                    .isUnmodifiable();
        }

        @Test
        @DisplayName("状态码与描述必须与数据库既有取值一致（改 code 会让存量数据全部错位）")
        void codesMustMatchLegacyValues() {
            // t_disposal_order.status 的历史取值：1待确认 2已确认 3运输中 4处置中 5已完成 6已取消
            assertThat(OrderStatusEnum.PENDING.getCode()).isEqualTo(1);
            assertThat(OrderStatusEnum.CONFIRMED.getCode()).isEqualTo(2);
            assertThat(OrderStatusEnum.SHIPPING.getCode()).isEqualTo(3);
            assertThat(OrderStatusEnum.DISPOSING.getCode()).isEqualTo(4);
            assertThat(OrderStatusEnum.COMPLETED.getCode()).isEqualTo(5);
            assertThat(OrderStatusEnum.CANCELLED.getCode()).isEqualTo(6);
        }
    }
}
