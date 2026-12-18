package com.example.project.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.example.project.global.hashid.HashidToLongConverter;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {

        registry.addMapping("/**")
                .allowedOriginPatterns(allowedOrigins.asArray()) // app.cors.allowed-origins (AllowedOrigins 참고)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("*")
                .allowCredentials(true);
    }
    
    private final HashidToLongConverter hashidToLongConverter;
    private final AllowedOrigins allowedOrigins;

    public WebConfig(HashidToLongConverter hashidToLongConverter, AllowedOrigins allowedOrigins) {
        this.hashidToLongConverter = hashidToLongConverter;
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(hashidToLongConverter);
    }
}
