package com.solidwaste.waste.dto;

import lombok.Data;

/**
 * 固废查询DTO — 支持多维筛选
 * <p>
 * 作为公开市场列表接口 {@code GET /api/public/waste/list} 的查询参数载体，
 * 由 Spring MVC 按同名字段绑定（非 JSON 请求体，因此不加 {@code @RequestBody}）。
 * 多个条件之间是 <b>AND</b> 关系，逐个非空才拼进 SQL，为空的条件直接跳过，
 * 所以「不传」等于「不筛选」，而不是「筛选该字段为 null 的行」。
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>分页参数必须由调用方归一化</b>：Controller 会在调用业务方法前用
 *       {@code PageUtils.normalizePage/normalizeSize} 处理，业务层不再二次校验。
 *       若绕过 Controller 直接调用 Service，请自行保证 page ≥ 1 且 size 不超过上限，
 *       否则可能构造出超大 LIMIT 拖垮数据库。</li>
 *   <li><b>status 由服务端强制赋值</b>：公开列表接口会无条件 {@code setStatus(1)}，
 *       客户端传入的 status 会被覆盖，因此本字段在公开接口上不可作为筛选条件使用。</li>
 *   <li><b>keyword 与 wasteName 二选一</b>：业务层优先取 keyword，keyword 为空时才退回 wasteName，
 *       两者同时传入时 wasteName 被忽略。这是为兼容前端字段改名而保留的过渡设计。</li>
 *   <li><b>city / categoryId / hazardLevel 是实际的筛选维度</b>：
 *       city 通过产生企业所在城市反查企业ID后再过滤固废，不是固废表的直接字段。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>{@code producerId} 与 {@code region} <b>当前未参与任何过滤</b>，传入不会生效，
 *       也不会报错。它们是为兼容旧前端参数保留的字段，排查「筛选不生效」时先确认用的是哪个字段。</li>
 *   <li>{@code city} 走的是「先查企业、再用企业ID IN 查固废」的两段式查询，
 *       若城市下没有企业，业务层会直接短路返回空分页（不会执行固废查询）。</li>
 *   <li>{@code categoryId} 传一级分类时会自动展开其全部直接子分类，
 *       因此传入父级分类得到的结果是「父级 + 子级」的并集，可能超出只选父级的直觉预期。</li>
 *   <li>本类字段全部可空，没有加任何 Bean Validation 注解，
 *       非法取值（如 hazardLevel=99）不会在参数绑定阶段被拦截，只会查出空结果。</li>
 * </ul>
 */
@Data
public class WasteQueryDTO {

    /** 当前页码 */
    private Integer page = 1;

    /** 每页大小 */
    private Integer size = 10;

    /** 固废名称(模糊搜索) */
    private String wasteName;

    /** 前端关键词搜索(映射到wasteName) */
    private String keyword;

    /** 分类ID */
    private Long categoryId;

    /** 产生企业ID */
    private Long producerId;

    /** 状态 */
    private Integer status;

    /** 危害等级：1一般,2关注,3危险 */
    private Integer hazardLevel;

    /** 所在城市 */
    private String city;

    /** 地区关键字(兼容旧参数) */
    private String region;
}
