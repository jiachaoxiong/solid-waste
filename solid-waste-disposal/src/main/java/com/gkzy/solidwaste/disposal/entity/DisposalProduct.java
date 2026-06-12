package com.gkzy.solidwaste.disposal.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 再生产品实体 —— 处置企业通过固废资源化利用生产的产品
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposal_product")
public class DisposalProduct extends BaseEntity {

    /** 处置企业ID */
    private Long disposerId;

    /** 产品名称 */
    private String productName;

    /** 产品描述 */
    private String productDesc;

    /** 原料固废描述 */
    private String sourceWaste;

    /** 产品图片(JSON) */
    private String images;

    /** 状态：1上架,0下架 */
    private Integer status;
}
