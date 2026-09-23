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
 * <p>
 * <b>字段语义补充</b>：
 * <ul>
 *   <li>{@code wasteId}：目标固废信息ID，必填；服务层会据此查出固废并校验其仍处于「待处置」。</li>
 *   <li>{@code quotedPrice}：处置企业给出的报价，单位元，必填，需为非负数值。</li>
 *   <li>{@code agreedQuantity}：本次约定处置的吨数，必填，允许小于固废发布总量（分批处置）。</li>
 *   <li>{@code targetProduct}：选填，说明处置后能产出什么再生产品，用于产废企业评估方案。</li>
 * </ul>
 * <p>
 * <b>注意</b>：本 DTO <b>刻意不包含</b> disposerId —— 处置企业身份一律取自 JWT，
 * 由 Controller 调用 {@code CurrentUserUtil.getUserId()} 获取。若接受客户端传入的企业ID，
 * 任何登录企业都能冒用他人身份接单。
 * <p>
 * <b>注意</b>：报价值与处置量的<b>合理性</b>（例如报价远低于市场、处置量超过固废总量）
 * 目前不做校验，只在 {@code @NotNull} 层面保证非空。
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
