package com.solidwaste.common;

import lombok.Data;
import java.util.List;

/**
 * 分页查询统一响应封装 —— 用于返回分页数据给前端
 * <p>
 * 包含分页元信息（总记录数、当前页码、每页大小）和当前页的数据列表。
 * 配合 MyBatis-Plus 的 {@code Page} 对象使用，通过静态工厂方法 {@link #of} 快速构建。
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
     *
     * @param total   总记录数
     * @param page    当前页码
     * @param size    每页大小
     * @param records 当前页数据列表
     * @param <T>     数据类型
     * @return 分页结果对象
     */
    public static <T> PageResult<T> of(long total, long page, long size, List<T> records) {
        PageResult<T> result = new PageResult<>();
        result.setTotal(total);
        result.setPage(page);
        result.setSize(size);
        result.setRecords(records);
        return result;
    }
}
