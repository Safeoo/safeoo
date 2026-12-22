package com.safeoo.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.safeoo.service.notice.i0490.FixtureI0490Client;
import com.safeoo.service.notice.i0490.HttpI0490Client;
import com.safeoo.service.notice.i0490.I0490Client;

import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(I0490Properties.class)
public class I0490Config {

    /** {@code safeoo.i0490.mode}에 따라 실제 호출 또는 fixture 구현을 쓴다. 키가 없어도 앱은 뜨고, 호출할 때 실패한다(§10.7). */
    @Bean
    I0490Client i0490Client(I0490Properties properties) {
        if (properties.mode() == I0490Properties.Mode.FIXTURE) {
            return new FixtureI0490Client(Path.of(properties.fixturePath()), properties.fixtureCase(), JsonMapper.builder().build());
        }
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        RestClient restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
        return new HttpI0490Client(restClient, properties.apiKey());
    }
}
