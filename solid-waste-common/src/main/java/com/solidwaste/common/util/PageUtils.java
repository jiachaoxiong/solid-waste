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
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>归一化策略是「<b>纠正而不报错</b>」：非法值一律替换为默认值，超限值截断为上限。
 *       这样前端传参不规范时接口仍可用，代价是调用方无法感知参数被改写。</li>
 *   <li>本类<b>无状态</b>且全部为静态方法，可安全并发调用；类为 {@code final}、构造器私有，
 *       不可实例化。</li>
 *   <li>上限 {@link #MAX_SIZE} 是常量而非配置项：如确需分页导出更大数据量，
 *       应另开专门的导出接口（流式写出），而不是调大这个值。</li>
 * </ul>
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

    /**
     * 私有构造器 —— 工具类禁止实例化
     */
    private PageUtils() {
        // 工具类禁止实例化
    }

    /**
     * 归一化页码：null 或小于 1 时返回 {@link #DEFAULT_PAGE}
     * <p>
     * <b>注意</b>：本方法<b>不</b>校验页码是否超过总页数。超出范围的页会由数据库返回空列表，
     * 前端应依据 {@code total} 自行把页码收敛回有效区间，否则会停在空白页。
     *
     * @param page 原始页码（可能为 null）
     * @return 合法的页码（≥ 1），非法入参统一返回 {@link #DEFAULT_PAGE}
     */
    public static int normalizePage(Integer page) {
        // 用三元表达式一次覆盖 null 与小于 1 两种非法情况，避免调用方写重复判空
        return (page == null || page < DEFAULT_PAGE) ? DEFAULT_PAGE : page;
    }

    /**
     * 归一化每页条数：null 或小于 1 时返回 {@link #DEFAULT_SIZE}；超过 {@link #MAX_SIZE} 时截断为上限。
     * <p>
     * 采用「截断」而非「报错」，避免前端传入较大 size 时直接把请求打成 400。
     * <p>
     * <b>注意</b>：入参声明为 {@code Integer}（包装类型）以兼容前端不传参的情况；
     * 若调用方传入的是基本类型 int，装箱后同样适用，但 null 分支永远不会走到。
     *
     * @param size 原始每页条数（可能为 null）
     * @return 合法的每页条数（1 ~ {@link #MAX_SIZE}）
     */
    public static int normalizeSize(Integer size) {
        // 非法值（未传 / 非正数）回落到默认值，而不是抛异常阻断请求
        if (size == null || size < 1) {
            return DEFAULT_SIZE;
        }
        // 超过上限时截断，保护数据库与内存（避免超大 LIMIT 与超大结果集）
        return Math.min(size, MAX_SIZE);
    }
}
