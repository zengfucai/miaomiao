package com.miaomiao.user.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class AssignRolesRequest {

    @NotNull(message = "角色列表不能为空")
    private List<String> roleCodes;
}