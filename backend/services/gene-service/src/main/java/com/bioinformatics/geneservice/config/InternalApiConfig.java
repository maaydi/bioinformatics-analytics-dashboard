package com.bioinformatics.geneservice.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(InternalApiProperties.class)
public class InternalApiConfig {

    @Bean
    public FilterRegistrationBean<RequestBodyLimitFilter> internalRequestBodyLimitFilter(InternalApiProperties limits) {
        var registration = new FilterRegistrationBean<>(
                new RequestBodyLimitFilter(limits.maxRequestSize().toBytes()));
        registration.addUrlPatterns("/internal/*");
        return registration;
    }
}
