package com.tfdsimoes.subscription.common.redis;

import tools.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Registers shared stream names and event serialization without replacing Boot Redis templates. */
@AutoConfiguration
@EnableConfigurationProperties(RedisStreamProperties.class)
public class RedisStreamAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    RedisStreamEventSerializer redisStreamEventSerializer(ObjectMapper objectMapper) {
        return new RedisStreamEventSerializer(objectMapper);
    }
}
