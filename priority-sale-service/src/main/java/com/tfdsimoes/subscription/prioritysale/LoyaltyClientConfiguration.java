package com.tfdsimoes.subscription.prioritysale;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class LoyaltyClientConfiguration {

    @Bean
    LoyaltyProfileClient loyaltyProfileClient(
            RestClient.Builder builder,
            @Value("${loyalty.base-url}") String baseUrl,
            @Value("${loyalty.api-key}") String apiKey,
            @Value("${loyalty.connect-timeout:PT2S}") Duration connectTimeout,
            @Value("${loyalty.read-timeout:PT5S}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        RestClient restClient = builder
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
        return emailAddress -> restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/loyalty")
                        .queryParam("emailAddress", emailAddress)
                        .build())
                .header("X-Api-Key", apiKey)
                .retrieve()
                .body(LoyaltyProfile.class);
    }
}
