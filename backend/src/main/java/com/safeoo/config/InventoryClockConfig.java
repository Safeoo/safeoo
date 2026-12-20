package com.safeoo.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class InventoryClockConfig {
    @Bean
    Clock inventoryClock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
