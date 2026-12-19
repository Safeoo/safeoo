package com.safeoo.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 경로 변환은 내장 Tomcat이 {@code ../}를 거부해서 실패했다. 모의 서블릿 환경은 거부하지 않으므로 Tomcat을 띄워 확인한다. */
class IngestPropertiesTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner(
            AnnotationConfigServletWebServerApplicationContext::new)
            .withUserConfiguration(PropertiesConfig.class);

    @Test
    @DisplayName("data-dir을 지정하지 않으면 ../data 아래 폴더를 쓴다")
    void usesDefaultDataDir() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertFolders(context.getBean(IngestProperties.class), Path.of("..", "data"));
        });
    }

    @Test
    @DisplayName("application.yml처럼 ../data를 값으로 줘도 시작한다")
    void acceptsRelativeParentDir() {
        runner.withPropertyValues("safeoo.ingest.data-dir=../data").run(context -> {
            assertThat(context).hasNotFailed();
            assertFolders(context.getBean(IngestProperties.class), Path.of("..", "data"));
        });
    }

    private static void assertFolders(IngestProperties properties, Path dataDir) {
        assertThat(properties.inboxDir()).isEqualTo(dataDir.resolve("inbox"));
        assertThat(properties.archiveDir()).isEqualTo(dataDir.resolve("archive"));
        assertThat(properties.rejectedDir()).isEqualTo(dataDir.resolve("rejected"));
    }

    @Configuration
    @EnableConfigurationProperties(IngestProperties.class)
    static class PropertiesConfig {

        @Bean
        TomcatServletWebServerFactory webServerFactory() {
            return new TomcatServletWebServerFactory(0);
        }
    }
}
