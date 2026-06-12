package com.gkzy.solidwaste.waste.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 固废分类目录实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_waste_category")
public class WasteCategory extends BaseEntity {

    /** 父分类ID */
    private Long parentId;

    /** 分类名称 */
    private String categoryName;

    /** 分类编码 */
    private String categoryCode;

    /** 分类描述 */
    private String description;

    /** 排序 */
    private Integer sortOrder;
}
