package com.miaomiao.user.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginRequest {

    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;

    /** 保持登录；false（默认）表示公共设备仅本次浏览器会话有效 */
    private Boolean rememberMe = Boolean.FALSE;

    /** 保持登录天数，支持 7/30/90，默认 30 */
    private Integer rememberDays = 30;
}