package com.example.project.global.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
@EnableConfigurationProperties(CorsProperties.class)
public class AllowedOriginsConfig {

    @Bean
    public AllowedOrigins allowedOrigins(CorsProperties props, Environment env) {
        return AllowedOrigins.resolve(props, env);
    }
}
