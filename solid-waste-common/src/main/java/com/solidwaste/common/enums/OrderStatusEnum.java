package com.solidwaste.common.enums;

import lombok.Getter;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 处置订单状态枚举 —— 跟踪固废处置订单从产生到完成的全生命周期
 * <p>
 * 正常流转路径：PENDING 待确认 → CONFIRMED 已确认 → SHIPPING 运输中 → DISPOSING 处置中 → COMPLETED 已完成
 * <p>
 * 异常流转：PENDING 可转到 CANCELLED 已取消
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>{@code code} 直接决定订单表的 {@code status} 列取值，注意它从 <b>1</b> 开始而非 0，
 *       不要与数组下标混用。</li>
 *   <li><b>状态迁移规则已内聚到本枚举</b>（{@link #canTransitionTo}）——
 *       修复前 Service 层<b>完全不校验</b>流转合法性，处置企业可以跳过「运输中/处置中」
 *       直接把订单标记为已完成，也可以把已完成订单回退到任意状态；
 *       产废企业甚至能把<b>已取消</b>的订单置为已完成。脏状态会直接污染统计与结算口径。</li>
 *   <li>迁移表是<b>唯一</b>的规则来源：新增状态或调整流转时只改这里的
 *       {@link #ALLOWED_TRANSITIONS}，Service 层不需要各自维护判断。</li>
 *   <li>本枚举提供 {@link #fromCode} 反查方法，不要依赖 {@code ordinal()}。</li>
 *   <li>{@code desc} 是给用户看的中文文案，前端不应基于文案做逻辑判断，逻辑必须基于 {@code code}。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Getter
public enum OrderStatusEnum {

    /** 待确认 —— 处置企业已提交处置方案（即"接单"），等待产废企业确认 */
    PENDING(1, "待确认"),

    /** 已确认 —— 产废企业已确认该处置方案，订单正式成立 */
    CONFIRMED(2, "已确认"),

    /** 运输中 —— 固废正在从产生企业运往处置企业 */
    SHIPPING(3, "运输中"),

    /** 处置中 —— 固废已到达处置企业，正在进行处置作业 */
    DISPOSING(4, "处置中"),

    /** 已完成 —— 固废处置完成，订单终结 */
    COMPLETED(5, "已完成"),

    /** 已取消 —— 订单被取消（仅「待确认」阶段可取消） */
    CANCELLED(6, "已取消");

    /**
     * 状态码 —— 存储在数据库中的数值
     */
    private final int code;

    /**
     * 状态描述 —— 用于前端展示的中文文本
     */
    private final String desc;

    /**
     * 状态迁移表 —— 定义每个状态<b>允许</b>迁移到的目标状态集合
     * <p>
     * 规则设计说明：
     * <ul>
     *   <li><b>只允许前进，不允许回退</b>：订单是业务凭证，回退会让「已完成」的处置量
     *       被重新计入未完成，统计口径失真；且回退通常意味着有人想掩盖操作失误。</li>
     *   <li><b>不允许跳级</b>：CONFIRMED 不能直接跳到 COMPLETED。
     *       运输与处置是两个真实的物理阶段，跳过会让「运输里程」「处置周期」等
     *       业务数据失去意义，也让产废方失去中途叫停的机会。</li>
     *   <li><b>取消只在 PENDING 开放</b>：一旦产废方确认（CONFIRMED），订单即成立，
     *       此后只能走完流程。修复前 {@code cancelOrder} 的校验其实已经是这样，
     *       这里把它固化为迁移表的一部分，避免两处规则漂移。</li>
     *   <li><b>终态不可再迁移</b>：COMPLETED 与 CANCELLED 的目标集合为空。</li>
     * </ul>
     * <p>
     * <b>注意</b>：这是「状态机是否合法」的校验，<b>不替代归属校验</b> ——
     * 谁有资格发起迁移仍由 Service 层判定（处置方推进进度、产废方确认与完成）。
     */
    private static final Map<OrderStatusEnum, Set<OrderStatusEnum>> ALLOWED_TRANSITIONS;

    static {
        Map<OrderStatusEnum, Set<OrderStatusEnum>> transitions = new EnumMap<>(OrderStatusEnum.class);
        // 待确认 → 已确认（产废方确认方案）或 已取消（任一方取消）
        transitions.put(PENDING, EnumSet.of(CONFIRMED, CANCELLED));
        // 已确认 → 运输中（处置方开始运输）
        transitions.put(CONFIRMED, EnumSet.of(SHIPPING));
        // 运输中 → 处置中（固废到厂）
        transitions.put(SHIPPING, EnumSet.of(DISPOSING));
        // 处置中 → 已完成（处置完毕）
        transitions.put(DISPOSING, EnumSet.of(COMPLETED));
        // 终态：不可再迁移
        transitions.put(COMPLETED, EnumSet.noneOf(OrderStatusEnum.class));
        transitions.put(CANCELLED, EnumSet.noneOf(OrderStatusEnum.class));
        ALLOWED_TRANSITIONS = transitions;
    }

    /**
     * 枚举构造器 —— 由 JVM 在类加载时按常量声明顺序调用，业务代码无法手动触发。
     *
     * @param code 状态码，入库值，取值 1~6，与常量声明顺序无关
     * @param desc 状态描述，面向用户展示的中文文案
     */
    OrderStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 按状态码反查枚举
     * <p>
     * 修复前项目内没有反查方法，代码里散落着 {@code status == 5} 这类硬编码字面量
     * （见 {@code StatisticsServiceImpl}），枚举取值一旦调整编译器不会提醒。
     *
     * @param code 状态码，可为 null
     * @return 对应的枚举；code 为 null 或不在 1~6 范围内时返回 {@link Optional#empty()}
     */
    public static Optional<OrderStatusEnum> fromCode(Integer code) {
        if (code == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(status -> status.code == code)
                .findFirst();
    }

    /**
     * 判断是否允许从当前状态迁移到目标状态
     * <p>
     * <b>注意</b>：本方法只判断「状态机合法性」，不判断「谁有资格发起」——
     * 归属校验仍在 Service 层。
     *
     * @param target 目标状态，可为 null（视为非法）
     * @return true-该迁移被状态机允许
     */
    public boolean canTransitionTo(OrderStatusEnum target) {
        if (target == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    /**
     * 当前状态允许迁移到的目标状态集合（只读）
     * <p>
     * 供错误提示与前端按钮可用性判断使用。
     *
     * @return 目标状态集合，永不为 null；终态返回空集
     */
    public Set<OrderStatusEnum> allowedTargets() {
        return Set.copyOf(ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()));
    }

    /**
     * 是否为终态（不可再迁移）
     *
     * @return true-已完成或已取消
     */
    public boolean isTerminal() {
        return allowedTargets().isEmpty();
    }
}
