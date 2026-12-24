package com.miaomiao.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class ProductRequest {

    @NotNull(message = "商品分类不能为空")
    private Long categoryId;
    private Long brandId;

    @NotBlank(message = "商品名称不能为空")
    private String name;
    private String subtitle;
    private String mainImage;
    private List<String> images = new ArrayList<>();
    private String description;

    /** PHYSICAL / VIRTUAL */
    private String productType = "PHYSICAL";

    /** [{"name":"颜色","values":["红","蓝"]}] */
    private List<SpecDef> specDefs = new ArrayList<>();

    /** CARD_KEY / REDEEM_CODE / DIGITAL_FILE / MEMBERSHIP / CUSTOM / NONE */
    private String virtualDeliveryType = "NONE";
    private Boolean autoDelivery = false;
    private String virtualFileUrl;
    /** 会员权益有效天数（MEMBERSHIP 交付时使用） */
    private Integer membershipDays;

    private Long freightTemplateId;
    private Integer weightGrams = 0;
    private Integer lengthMm = 0;
    private Integer widthMm = 0;
    private Integer heightMm = 0;
    private String shipAddress;

    private List<SkuItem> skus = new ArrayList<>();

    @Data
    public static class SpecDef {
        private String name;
        private List<String> values = new ArrayList<>();
    }

    @Data
    public static class SkuItem {
        /** 编辑时传已有 SKU id；新增不传 */
        private Long id;
        private String skuCode;
        /** {"颜色":"红","尺码":"XL"} */
        private Map<String, String> spec = new LinkedHashMap<>();
        @NotNull(message = "SKU 价格不能为空")
        private BigDecimal price;
        private BigDecimal originalPrice;
        private String imageUrl;
        /** 仅新增 SKU 时生效：初始库存 */
        private Integer initialStock = 0;
    }
}