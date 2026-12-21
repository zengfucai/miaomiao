package com.miaomiao.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;

import java.util.TimeZone;

/**
 * 全局时区配置：无论宿主系统时区是什么，JVM 内统一按北京时间运行。
 * （本类会被组件扫描并在应用/测试上下文中加载。）
 */
@Configuration
public class TimeZoneConfig {

    static {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
    }

    @PostConstruct
    public void init() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
    }
}