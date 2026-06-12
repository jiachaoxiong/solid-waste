package com.gkzy.solidwaste.waste.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 固废发布DTO
 */
@Data
public class WastePublishDTO {

    @NotNull(message = "固废分类不能为空")
    private Long categoryId;

    @NotBlank(message = "固废名称不能为空")
    private String wasteName;

    @NotNull(message = "数量不能为空")
    private BigDecimal quantity;

    private String unit;
    private String generationCycle;

    @NotBlank(message = "存放地址不能为空")
    private String storageAddress;

    private BigDecimal longitude;
    private BigDecimal latitude;
    private String composition;
    private Integer hazardLevel;
    private String images;
}
