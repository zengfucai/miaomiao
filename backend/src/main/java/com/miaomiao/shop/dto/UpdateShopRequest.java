package com.miaomiao.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class UpdateShopRequest {

    @NotBlank(message = "店铺名称不能为空")
    @Size(max = 100, message = "店铺名称不能超过100个字符")
    private String shopName;

    @Size(max = 255)
    private String logoUrl;

    @Size(max = 255)
    private String bannerUrl;

    @Size(max = 500)
    private String announcement;

    @Size(max = 1000)
    private String description;
}