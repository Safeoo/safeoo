package com.safeoo.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 주기 실행을 켠다 (F02-08). 주기는 {@code safeoo.*.cron} 설정값이고 {@code "-"}면 실행하지 않는다. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
