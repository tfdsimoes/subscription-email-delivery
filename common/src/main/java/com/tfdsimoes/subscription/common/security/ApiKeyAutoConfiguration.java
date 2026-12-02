package com.tfdsimoes.subscription.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;

/** Enables the API key filter when {@code security.api-key} is configured. */
@AutoConfiguration
@ConditionalOnProperty(name = "security.api-key")
public class ApiKeyAutoConfiguration {

    @Bean
    FilterRegistrationBean<ApiKeyFilter> apiKeyFilterRegistration(@Value("${security.api-key}") String apiKey) {
        return new FilterRegistrationBean<>(new ApiKeyFilter(apiKey));
    }
}
