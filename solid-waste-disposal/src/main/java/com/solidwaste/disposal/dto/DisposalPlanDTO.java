package com.solidwaste.disposal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 处置方案提交DTO
 * <p>
 * 处置企业针对某个固废信息提交处置方案时的请求体。
 * 包含处置方式、详细方案内容、报价和约定处置量等信息。
 * 提交后将生成一条处置订单，初始状态为「待确认」。
 *
 * @author solid-waste
 */
@Data
public class DisposalPlanDTO {

    /** 固废信息ID */
    @NotNull(message = "固废信息不能为空")
    private Long wasteId;

    /** 处置方式 */
    @NotBlank(message = "处置方式不能为空")
    private String disposalMethod;

    /** 处置方案详细内容 */
    @NotBlank(message = "处置方案不能为空")
    private String planContent;

    /** 再生产品描述 */
    private String targetProduct;

    /** 报价(元) */
    @NotNull(message = "报价不能为空")
    private BigDecimal quotedPrice;

    /** 约定处置量(吨) */
    @NotNull(message = "处置量不能为空")
    private BigDecimal agreedQuantity;
}
