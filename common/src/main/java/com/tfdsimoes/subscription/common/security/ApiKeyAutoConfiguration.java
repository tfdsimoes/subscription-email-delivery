package com.tfdsimoes.subscription.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/** Enables API-key authentication when a service configures {@code security.api-key}. */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "security.api-key")
public class ApiKeyAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(ApiKeyFilter.class)
    FilterRegistrationBean<ApiKeyFilter> apiKeyFilterRegistration(@Value("${security.api-key}") String apiKey) {
        var registration = new FilterRegistrationBean<>(new ApiKeyFilter(apiKey));
        registration.setName("apiKeyFilter");
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
