package com.solidwaste.disposal.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 再生产品实体 —— 处置企业通过固废资源化利用生产的产品
 * <p>
 * 对应表 {@code t_disposal_product}。
 * <p>
 * <b>职责</b>：沉淀处置企业的资源化利用成果（砖、骨料、燃料棒等），作为其处置能力的佐证对外展示，
 * 便于产废企业在挑选处置企业时参考。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li><b>软删除</b>：删除产品只把 {@code status} 置为 0（下架），记录仍在库中；
 *       查询列表时固定过滤 {@code status = 1}，因此下架产品对前端不可见但可追溯。</li>
 *   <li>{@code disposerId} 是<b>处置企业ID</b>而非用户ID，由 Controller 用
 *       {@code DisposerEnterpriseService#getCurrentEnterprise} 从 JWT 的 userId 解析而来。</li>
 *   <li>{@code images} 是图片地址的 JSON 数组字符串，不是结构化字段，前端需自行解析。</li>
 *   <li>继承 {@link com.solidwaste.common.BaseEntity}，id / 时间 / 审计 / 逻辑删除字段自动维护。</li>
 * </ul>
 * <p>
 * <b>注意</b>：实体没有「所属企业」之外的权限信息，任何按 id 的更新/删除都必须在 Service 层
 * 校验 {@code disposerId} 是否等于当前登录用户所属企业，否则会形成越权修改他人产品的漏洞。
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposal_product")
public class DisposalProduct extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /** 处置企业ID */
    private Long disposerId;

    /** 产品名称 */
    private String productName;

    /** 产品描述 */
    private String productDesc;

    /** 原料固废描述 */
    private String sourceWaste;

    /**
     * 产品类别，如「再生骨料」「再生砖」
     * <p>
     * 由 V3 迁移补上的列：在此之前前端有输入框、后端没有字段，填了会被静默丢弃。
     */
    private String category;

    /** 参考价格（元）—— 与 {@link #unit} 搭配使用，单独看"元"没有意义 */
    private BigDecimal price;

    /** 计量单位，如「吨」「立方米」 */
    private String unit;

    /** 产品图片(JSON) */
    private String images;

    /** 状态：1上架,0下架 */
    private Integer status;
}
