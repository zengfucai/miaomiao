package com.miaomiao.user.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginRequest {

    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;

    /** 保持登录30天；false 表示公共设备仅本次会话有效 */
    private Boolean rememberMe = Boolean.TRUE;
}