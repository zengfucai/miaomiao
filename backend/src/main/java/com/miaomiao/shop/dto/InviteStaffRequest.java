package com.miaomiao.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class InviteStaffRequest {

    @NotBlank(message = "被邀请用户名不能为空")
    private String username;

    @NotBlank(message = "角色不能为空")
    private String roleCode;

    @Size(max = 50, message = "岗位名称不能超过50个字符")
    private String title;
}