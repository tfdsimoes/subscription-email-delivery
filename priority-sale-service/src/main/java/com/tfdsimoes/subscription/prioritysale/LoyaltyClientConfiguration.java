package com.tfdsimoes.subscription.prioritysale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class LoyaltyClientConfiguration {

    @Bean
    LoyaltyProfileClient loyaltyProfileClient(
            RestClient.Builder builder,
            @Value("${loyalty.base-url}") String baseUrl,
            @Value("${loyalty.api-key}") String apiKey) {
        RestClient restClient = builder.baseUrl(baseUrl).build();
        return emailAddress -> restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/loyalty")
                        .queryParam("emailAddress", emailAddress)
                        .build())
                .header("X-Api-Key", apiKey)
                .retrieve()
                .body(LoyaltyProfile.class);
    }
}
