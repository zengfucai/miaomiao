package com.miaomiao.merchant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MerchantApplyRequest {

    @NotBlank(message = "商家名称不能为空")
    @Size(max = 100, message = "商家名称不能超过100个字符")
    private String merchantName;

    @Pattern(regexp = "ENTERPRISE|INDIVIDUAL", message = "商家类型只能为 ENTERPRISE 或 INDIVIDUAL")
    private String merchantType = "INDIVIDUAL";

    @NotBlank(message = "联系人不能为空")
    @Size(max = 50)
    private String contactName;

    @NotBlank(message = "联系电话不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "联系电话格式不正确")
    private String contactPhone;

    @Size(max = 64, message = "证件号不能超过64个字符")
    private String licenseNo;

    @Size(max = 255)
    private String licenseImage;

    @Size(max = 500, message = "说明不能超过500个字符")
    private String description;

    @NotBlank(message = "请填写店铺名称")
    @Size(min = 2, max = 60, message = "店铺名称需 2~60 个字符")
    private String shopName;

    @Size(max = 500)
    private String shopLogo;
}