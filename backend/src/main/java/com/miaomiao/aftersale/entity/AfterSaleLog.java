package com.miaomiao.aftersale.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class AfterSaleLog {
    private Long id;
    private Long afterSaleId;
    private String fromStatus;
    private String toStatus;
    private String operatorType;
    private Long operatorId;
    private String remark;
    private LocalDateTime createdAt;
}