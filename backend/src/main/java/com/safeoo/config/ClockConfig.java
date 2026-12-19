package com.safeoo.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 현재 시각은 이 Clock으로만 얻는다. 테스트에서 고정 시각으로 바꾼다(docs/CONVENTIONS.md §3.2). 모든 시각은 KST(§7.1). */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
