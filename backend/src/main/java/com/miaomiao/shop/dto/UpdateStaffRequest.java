package com.miaomiao.shop.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class UpdateStaffRequest {

    private String roleCode;

    @Size(max = 50, message = "岗位名称不能超过50个字符")
    private String title;

    @Pattern(regexp = "ACTIVE|REMOVED", message = "状态只能为 ACTIVE 或 REMOVED")
    private String status;
}