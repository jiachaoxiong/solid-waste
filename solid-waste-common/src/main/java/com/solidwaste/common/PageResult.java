package com.solidwaste.common;

import lombok.Data;
import java.util.List;

/**
 * 分页查询统一响应封装 —— 用于返回分页数据给前端
 * <p>
 * 包含分页元信息（总记录数、当前页码、每页大小）和当前页的数据列表。
 * 配合 MyBatis-Plus 的 {@code Page} 对象使用，通过静态工厂方法 {@link #of} 快速构建。
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>{@code records} 约定为<b>空列表而非 null</b>（如查询无结果时用 {@code List.of()}），
 *       前端可直接遍历，无需再做空判断。</li>
 *   <li>{@code total} 是<b>全量匹配数</b>而非当前页条数，前端据此计算总页数：
 *       {@code Math.ceil(total / size)}。注意当 {@code total=0} 时页码仍会回显请求值。</li>
 *   <li>{@code page} 与 {@code size} 是 {@code long}，与 MyBatis-Plus 的 {@code Page} 保持一致，
 *       避免大页号场景下的隐式类型转换歧义。</li>
 *   <li>本类只做结果封装，<b>不承担参数校验职责</b>；page/size 的合法化必须在查询下发前
 *       由 {@link com.solidwaste.common.util.PageUtils} 完成。</li>
 * </ul>
 *
 * @param <T> 数据列表中的元素类型
 * @author solid-waste
 */
@Data
public class PageResult<T> {

    /** 总记录数 —— 数据库中满足查询条件的记录总数 */
    private long total;

    /** 当前页码 —— 从 1 开始 */
    private long page;

    /** 每页大小 —— 每页展示的记录数 */
    private long size;

    /** 当前页的数据列表 */
    private List<T> records;

    /**
     * 静态工厂方法 —— 快速构建分页结果对象
     * <p>
     * 注意：此处<b>不会</b>对 {@code records} 做防御性拷贝，传入的列表若后续被修改，
     * 本对象持有的内容会同步变化；同时也不做 null 兜底，请在调用侧保证传入非 null 列表
     * （无数据时传 {@code List.of()} 或 {@code Collections.emptyList()}）。
     * <p>
     * 之所以用工厂方法而非直接 new + setter：调用点只需一行，且能强制四个字段同时赋值，
     * 避免遗漏 {@code total} 导致前端分页器显示错误。
     *
     * @param total   总记录数，来自 {@code Page#getTotal()}，不可为负
     * @param page    当前页码，从 1 开始
     * @param size    每页大小
     * @param records 当前页数据列表，不可为 null，无数据时传空列表
     * @param <T>     数据类型
     * @return 分页结果对象
     */
    public static <T> PageResult<T> of(long total, long page, long size, List<T> records) {
        PageResult<T> result = new PageResult<>();
        // 逐个赋值而非依赖构造器：字段保持可变是为了兼容 JSON 反序列化（如测试与缓存场景）
        result.setTotal(total);
        result.setPage(page);
        result.setSize(size);
        result.setRecords(records);
        return result;
    }
}
