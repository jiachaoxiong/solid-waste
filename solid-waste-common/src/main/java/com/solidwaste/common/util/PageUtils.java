package com.solidwaste.common.util;

/**
 * 分页参数归一化工具 —— 统一收口 page / size 的合法取值范围。
 * <p>
 * <b>为什么需要它</b>：分页参数直接来自客户端，若不设上限，{@code size=100000} 这类请求会让
 * 数据库与应用内存承受远超预期的压力（大范围扫描 + 大对象分配）。
 * <p>
 * <b>必须在哪里调用</b>：所有分页接口的入口（Controller），且要在查询下发到数据库<b>之前</b>。
 * 不要试图在 {@link com.solidwaste.common.PageResult} 里做拦截 —— 它只是结果封装，
 * 执行到那里时 LIMIT 早已发送给数据库，为时已晚。
 *
 * @author solid-waste
 */
public final class PageUtils {

    /** 默认页码 */
    public static final int DEFAULT_PAGE = 1;

    /** 默认每页条数 */
    public static final int DEFAULT_SIZE = 10;

    /** 每页条数上限 —— 超过此值的请求将被截断，而非报错 */
    public static final int MAX_SIZE = 100;

    private PageUtils() {
        // 工具类禁止实例化
    }

    /**
     * 归一化页码：null 或小于 1 时返回 {@link #DEFAULT_PAGE}
     *
     * @param page 原始页码（可能为 null）
     * @return 合法的页码（≥ 1）
     */
    public static int normalizePage(Integer page) {
        return (page == null || page < DEFAULT_PAGE) ? DEFAULT_PAGE : page;
    }

    /**
     * 归一化每页条数：null 或小于 1 时返回 {@link #DEFAULT_SIZE}；超过 {@link #MAX_SIZE} 时截断为上限。
     * <p>
     * 采用「截断」而非「报错」，避免前端传入较大 size 时直接把请求打成 400。
     *
     * @param size 原始每页条数（可能为 null）
     * @return 合法的每页条数（1 ~ {@link #MAX_SIZE}）
     */
    public static int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return DEFAULT_SIZE;
        }
        return Math.min(size, MAX_SIZE);
    }
}
