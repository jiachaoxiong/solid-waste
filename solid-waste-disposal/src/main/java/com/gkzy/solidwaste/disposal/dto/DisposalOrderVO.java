package com.gkzy.solidwaste.disposal.dto;

import com.gkzy.solidwaste.disposal.entity.DisposalOrder;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 处置订单VO —— 包含关联信息
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DisposalOrderVO extends DisposalOrder {

    /** 固废名称 */
    private String wasteName;

    /** 产生企业名称 */
    private String producerName;

    /** 处置企业名称 */
    private String disposerName;

    /** 订单状态描述 */
    private String statusDesc;
}
