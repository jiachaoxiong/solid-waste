package com.solidwaste.waste.dto;

import com.solidwaste.waste.entity.WasteInfo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 固废详情VO —— 包含企业和分类信息
 * <p>
 * 用于公开市场列表、固废公开详情以及产生企业端查询的<b>出参</b>：
 * 在固废实体 {@link WasteInfo} 的基础上，额外携带产生企业信息与分类名称，
 * 让前端一次请求即可完成详情渲染，不必再分别调用企业与分类接口。
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>通过继承实体来扩展字段</b>：本类 {@code extends WasteInfo}，
 *       因此天然拥有 id / status / publishTime / producerId / categoryId 等全部实体字段。
 *       转换时用 {@code BeanUtil.copyProperties(实体, vo)} 一次性拷贝（含继承来的字段），
 *       再逐个回填企业名称等派生字段。</li>
 *   <li><b>企业名称有两套字段名</b>：{@code producerName} 与 {@code enterpriseName} 语义完全相同，
 *       业务层会把两者赋成同一个值，仅为兼容不同版本前端而并存，新增代码建议统一用其中一个。</li>
 *   <li><b>enterpriseId 是企业ID</b>（{@code t_producer_enterprise.id}），
 *       <b>不是</b>登录用户ID；同时它也不是固废表原有字段，而是从企业表回填的。</li>
 *   <li><b>派生字段允许为 null</b>：分类或企业被逻辑删除、或固废的 producerId 指向已删企业时，
 *       {@code categoryName} / {@code enterpriseName} 等字段会保持 null，
 *       前端必须做空值兜底（业务层只做判空跳过，不会抛异常）。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>派生字段是<b>逐条按需查询</b>填充的（每条固废各查一次分类表与企业表），
 *       分页 size 越大往返数据库次数越多。若要优化性能，应改为批量 {@code selectBatchIds} 回填，
 *       而不是单纯调大分页上限。</li>
 *   <li>继承实体意味着本 VO 会暴露实体的全部字段（含 status、producerId、经纬度等），
 *       <b>不要</b>把本类当作企业敏感信息的隔离层使用。</li>
 *   <li>本类未做字段脱敏，{@code contactPhone}、{@code enterpriseAddress} 等会原样返回给
 *       公开接口的匿名调用方，是否可公开由业务方决定。</li>
 * </ul>
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WasteDetailVO extends WasteInfo {

    /** 产生企业名称（与 enterpriseName 同义，前端兼容） */
    private String producerName;

    /** 产生企业名称（前端字段名） */
    private String enterpriseName;

    /** 产生企业ID（前端字段名） */
    private Long enterpriseId;

    /** 企业信用代码 */
    private String creditCode;

    /** 企业地址 */
    private String enterpriseAddress;

    /** 企业联系电话 */
    private String contactPhone;

    /** 分类名称 */
    private String categoryName;

    /** 企业所在城市 */
    private String enterpriseCity;
}
