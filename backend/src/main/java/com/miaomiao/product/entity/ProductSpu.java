package com.miaomiao.product.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class ProductSpu {

    private Long id;
    private Long shopId;
    private Long merchantId;
    private Long categoryId;
    private Long brandId;
    private String name;
    private String subtitle;
    private String mainImage;
    private String images;
    private String description;
    private String productType;
    private String specDefs;
    private String virtualDeliveryType;
    private Boolean autoDelivery;
    private String virtualFileUrl;
    private Integer membershipDays;
    private Long freightTemplateId;
    private Integer weightGrams;
    private Integer lengthMm;
    private Integer widthMm;
    private Integer heightMm;
    private String shipAddress;
    private String status;
    private Boolean approved;
    private Boolean stockAutoOff;
    private String statusBeforeFreeze;
    private String rejectReason;
    private Integer salesCount;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime publishedAt;

    // 闈炶〃瀛楁
    private Boolean autoApproved;
    private String autoReviewReason;
    private List<ProductSku> skus;
    private Map<String, Object> pendingRevision;
    private String categoryName;
    private String brandName;
    private String shopName;
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
    private String freightLabel;
    private BigDecimal freightFirstPrice;
    private LocalDateTime viewedAt;
}
