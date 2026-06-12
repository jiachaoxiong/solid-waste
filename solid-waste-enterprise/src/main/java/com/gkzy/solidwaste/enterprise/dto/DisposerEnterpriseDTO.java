package com.gkzy.solidwaste.enterprise.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 处置企业信息DTO
 */
@Data
public class DisposerEnterpriseDTO {

    @NotBlank(message = "企业名称不能为空")
    private String enterpriseName;

    private String creditCode;
    private String address;
    private String province;
    private String city;
    private String district;
    private BigDecimal longitude;
    private BigDecimal latitude;

    @NotBlank(message = "联系人不能为空")
    private String contactPerson;

    @NotBlank(message = "联系电话不能为空")
    private String contactPhone;

    @NotNull(message = "年处置能力不能为空")
    private BigDecimal disposalCapacity;

    /** 可处置固废类型(逗号分隔的分类ID) */
    private String disposalTypes;

    private String licenseUrl;
}
