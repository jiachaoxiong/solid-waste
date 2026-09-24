package com.solidwaste.disposal.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 再生产品DTO
 * <p>
 * 新增 / 修改再生产品时的请求体。
 * <p>
 * <b>职责</b>：承载前端提交的产品可编辑字段，由 Service 层用
 * {@code BeanUtil.copyProperties} 拷贝进 {@link com.solidwaste.disposal.entity.DisposalProduct} 实体。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li>只有名称做非空校验，其余字段均选填。</li>
 *   <li>更新的实现里显式忽略了 {@code id}、{@code disposerId}、{@code createTime}，
 *       所以本 DTO 即使被塞入同名字段也无法篡改归属企业。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code images} 期望是图片地址的 JSON 数组字符串；服务层不做格式校验，
 * 前端传入非法 JSON 时会原样落库，读取方需自行兜底。
 *
 * @author solid-waste
 */
@Data
public class DisposalProductDTO {

    /** 产品名称 —— 必填，不能为空白字符串 */
    @NotBlank(message = "产品名称不能为空")
    private String productName;

    /** 产品描述 —— 选填，用于前端展示的产品介绍 */
    private String productDesc;
    /** 原料固废描述 —— 选填，说明该再生产品由哪类固废资源化而来 */
    private String sourceWaste;

    /**
     * 产品类别 —— 选填，如「再生骨料」「再生砖」
     * <p>
     * V3 迁移补上了库列：此前前端有输入框而后端没有字段，填了会被静默丢弃。
     */
    private String category;

    /** 参考价格（元）—— 选填；与 {@code unit} 搭配使用，单独看"元"没有意义 */
    private BigDecimal price;

    /** 计量单位 —— 选填，如「吨」「立方米」 */
    private String unit;

    /** 产品图片 —— 选填，图片地址的 JSON 数组字符串 */
    private String images;
}
