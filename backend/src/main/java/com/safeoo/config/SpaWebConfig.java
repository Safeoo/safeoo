package com.safeoo.config;

import java.io.IOException;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Vue 화면(빌드 결과 {@code classpath:/static/})을 제공한다.
 * 화면 주소(예: {@code /inventory})로 바로 들어오거나 새로고침해도 {@code index.html}을 돌려줘 Vue Router가 처리하게 한다.
 * {@code /api}·{@code /actuator}와 확장자가 있는 파일 요청은 대신 응답하지 않는다(없으면 404).
 */
@Configuration
public class SpaWebConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
            .addResourceLocations("classpath:/static/")
            .resourceChain(true)
            .addResolver(new PathResourceResolver() {
                @Override
                protected Resource getResource(String resourcePath, Resource location) throws IOException {
                    Resource requested = location.createRelative(resourcePath);
                    if (requested.exists() && requested.isReadable()) {
                        return requested;
                    }
                    if (resourcePath.startsWith("api/") || resourcePath.startsWith("actuator/")
                            || resourcePath.contains(".")) {
                        return null;
                    }
                    Resource index = location.createRelative("index.html");
                    return index.exists() ? index : null;
                }
            });
    }
}
