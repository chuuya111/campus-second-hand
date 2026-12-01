package com.campus.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.mybatis.spring.annotation.MapperScan;

import java.time.Clock;

@MapperScan("com.campus.backend.mapper")
@EnableScheduling
@SpringBootApplication
public class CampusBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(CampusBackendApplication.class, args);
    }

    /**
     * 系统时钟。业务代码统一通过注入的 Clock 取当前时间，便于测试固定 24 小时边界。
     */
    @Bean
    public Clock systemClock() {
        return Clock.systemDefaultZone();
    }
}