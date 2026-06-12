package com.gkzy.solidwaste.enterprise.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 产生企业信息DTO
 */
@Data
public class ProducerEnterpriseDTO {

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

    private String industryType;
    private String licenseUrl;
}
