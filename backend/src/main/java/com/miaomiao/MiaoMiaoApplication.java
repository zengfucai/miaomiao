package com.miaomiao;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.miaomiao.**.mapper")
public class MiaoMiaoApplication {

    public static void main(String[] args) {
        SpringApplication.run(MiaoMiaoApplication.class, args);
    }
}