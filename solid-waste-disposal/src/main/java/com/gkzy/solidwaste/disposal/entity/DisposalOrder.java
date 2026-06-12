package com.gkzy.solidwaste.disposal.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 处置订单实体 —— 固废处置业务核心数据
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposal_order")
public class DisposalOrder extends BaseEntity {

    /** 订单编号（SW + 时间戳 + 随机数） */
    private String orderNo;

    /** 固废信息ID */
    private Long wasteId;

    /** 产生企业ID */
    private Long producerId;

    /** 处置企业ID */
    private Long disposerId;

    /** 处置方案内容 */
    private String planContent;

    /** 处置方式（回收/填埋/焚烧/资源化） */
    private String disposalMethod;

    /** 再生产品描述 */
    private String targetProduct;

    /** 报价(元) */
    private BigDecimal quotedPrice;

    /** 约定处置量(吨) */
    private BigDecimal agreedQuantity;

    /** 运输路线(JSON) */
    private String transportRoute;

    /** 预计距离(公里) */
    private BigDecimal estimatedDistance;

    /** 预估运输成本(元) */
    private BigDecimal estimatedCost;

    /** 状态：1待确认,2已确认,3运输中,4处置中,5已完成,6已取消 */
    private Integer status;

    /** 完成时间 */
    private LocalDateTime completeTime;

    /** 评价(1-5星) */
    private Integer rating;

    /** 评价备注 */
    private String remark;
}
