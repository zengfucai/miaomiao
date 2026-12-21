package com.miaomiao.fulfillment.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class OrderLogisticsTrace {
    private Long id;
    private Long deliveryId;
    private LocalDateTime traceTime;
    private String description;
    private String location;
    private LocalDateTime createdAt;
}