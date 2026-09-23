package com.solidwaste.disposal.dto;

import lombok.Data;

/**
 * 固废市场查询DTO —— 处置企业浏览可处置固废时的多维筛选条件
 * <p>
 * <b>职责</b>：作为 {@code GET /api/disposer/waste/market} 的查询参数载体，
 * 各字段对应固废市场列表的一组可选过滤条件（全部为 null 时表示不限制）。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li>所有筛选条件之间是「与」的关系，由 {@code DisposalServiceImpl#browseMarket} 依次追加到
 *       {@code LambdaQueryWrapper} 上。</li>
 *   <li>{@code categoryId} 传父级分类时会被自动展开为该父级及其全部子分类，
 *       传子级分类则精确匹配。</li>
 *   <li>{@code city} 是<b>产生企业所在城市</b>（固废表本身没有城市字段），
 *       实现上先查企业ID再回查固废。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code minQuantity} / {@code maxQuantity} 目前在服务端<b>尚未参与过滤</b>，
 * 传入不会报错但也不会生效；需要数量区间筛选时必须先补实现。
 * <p>
 * <b>注意</b>：{@code page} / {@code size} 的合法性由 Controller 调用
 * {@link com.solidwaste.common.util.PageUtils} 归一化（size 上限 100），
 * 服务层直接使用时不再重复校验。
 *
 * @author solid-waste
 */
@Data
public class MarketQueryDTO {

    /** 当前页码，默认第 1 页；非法值（null 或小于 1）由 PageUtils 归一化为 1 */
    private Integer page = 1;
    /** 每页条数，默认 10 条；超过 100 会被 PageUtils 截断为 100 */
    private Integer size = 10;

    /** 固废名称关键字 */
    private String keyword;

    /** 固废分类ID */
    private Long categoryId;

    /** 地区(城市名) */
    private String city;

    /** 危害等级 */
    private Integer hazardLevel;

    /** 数量范围-最小值(吨) */
    private Double minQuantity;

    /** 数量范围-最大值(吨) */
    private Double maxQuantity;
}
