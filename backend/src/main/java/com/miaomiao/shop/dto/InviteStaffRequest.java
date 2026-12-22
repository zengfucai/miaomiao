package com.miaomiao.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class InviteStaffRequest {

    @NotBlank(message = "被邀请用户名不能为空")
    private String username;

    private String roleCode;

    /** 多角色场景：可同时分配多个店铺角色 */
    private java.util.List<String> roleCodes;

    @Size(max = 50, message = "岗位名称不能超过50个字符")
    private String title;
}