package com.cowork.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

/** Phục vụ ảnh đã tải lên tại {@code /uploads/**}. Tên file là UUID nên không đoán được. */
@Configuration
class UploadConfig implements WebMvcConfigurer {

    private final UploadProperties properties;

    UploadConfig(UploadProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(Path.of(properties.directory()).toAbsolutePath().normalize().toUri() + "/");
    }
}
