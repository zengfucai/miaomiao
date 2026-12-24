package com.miaomiao.aftersale.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class AfterSale {
    private Long id;
    private String afterSaleNo;
    private Long orderId;
    private Long subOrderId;
    private Long shopId;
    private Long orderItemId;
    private Long userId;
    private String type;
    private Integer quantity;
    private BigDecimal refundAmount;
    private BigDecimal freightRefundAmount;
    private String reason;
    private String description;
    private String evidence;
    private String status;
    private String merchantRemark;
    private String rejectReason;
    private String returnCarrier;
    private String returnTrackingNo;
    private LocalDateTime returnShippedAt;
    private String exchangeCarrier;
    private String exchangeTrackingNo;
    private LocalDateTime exchangeShippedAt;
    private Long platformOperatorId;
    private String platformResult;
    private String platformRemark;
    private LocalDateTime platformTime;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 联表展示字段
    private String orderNo;
    private String shopName;
    private String buyerName;
    private String spuName;
    private String skuCode;
    private String specJson;
    private String imageUrl;
    private java.math.BigDecimal unitPrice;
    private String productType;
    private String virtualDeliveryType;
}