package com.miaomiao.shipping.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class FreightTemplateRequest {

    @NotBlank(message = "模板名称不能为空")
    @Size(max = 100, message = "模板名称不能超过100个字符")
    private String name;

    @NotBlank(message = "计费方式不能为空")
    @Pattern(regexp = "PIECE|WEIGHT", message = "计费方式只能为 PIECE 或 WEIGHT")
    private String chargeType;

    private Boolean freeEnabled = false;

    private java.math.BigDecimal freeAmount;

    @Valid
    @NotEmpty(message = "至少需要一条运费规则")
    private List<RuleItem> rules;

    @Data
    public static class RuleItem {
        /** 地区编码，逗号分隔；ALL 表示默认规则 */
        private String regionCodes = "ALL";
        private Integer firstUnit;
        private java.math.BigDecimal firstPrice;
        private Integer additionalUnit;
        private java.math.BigDecimal additionalPrice;
        private Boolean freeEnabled = false;
    }
}