package com.gkzy.solidwaste.disposal.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 再生产品DTO
 */
@Data
public class DisposalProductDTO {

    @NotBlank(message = "产品名称不能为空")
    private String productName;

    private String productDesc;
    private String sourceWaste;
    private String images;
}
