package com.miaomiao;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.miaomiao.**.mapper")
public class MiaoMiaoApplication {

    static {
        // 业务统一使用中国时区，避免服务器/开发机为其他时区时 LocalDateTime.now() 偏移
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
    }

    public static void main(String[] args) {
        SpringApplication.run(MiaoMiaoApplication.class, args);
    }
}