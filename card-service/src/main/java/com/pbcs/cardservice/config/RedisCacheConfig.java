
package com.pbcs.cardservice.config;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;

import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
@ConditionalOnProperty(
        prefix = "pbcs.cache",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class RedisCacheConfig
        implements CachingConfigurer {

    public static final String TRANSACTION_DETAILS =
            "transaction-details";


    @Bean
    public RedisCacheManager cacheManager(
            RedisConnectionFactory connectionFactory,
            ObjectMapper objectMapper) {

        var serializer =
                new JacksonJsonRedisSerializer<>(
                        objectMapper,
                        CardTransactionResponse.class
                );

        RedisCacheConfiguration configuration =
                RedisCacheConfiguration.defaultCacheConfig()

                .entryTtl((key, value) ->
                Duration.ofSeconds(
                    ThreadLocalRandom.current()
                            .nextLong(240, 301)
                )
        )

                .disableCachingNullValues()

                .computePrefixWith(
                    cacheName ->
                        "pbcs:card-service:v1:"
                        + cacheName + "::"
                )

                .serializeKeysWith(
                    RedisSerializationContext.SerializationPair
                        .fromSerializer(
                            new StringRedisSerializer()
                        )
                )

                .serializeValuesWith(
                    RedisSerializationContext.SerializationPair
                        .fromSerializer(serializer)
                );


        RedisCacheWriter cacheWriter =
                RedisCacheWriter.create(
                        connectionFactory,
                        configurer ->
                            configurer.immediateWrites()
                );


        return RedisCacheManager
                .builder(cacheWriter)

                .withCacheConfiguration(
                        TRANSACTION_DETAILS,
                        configuration
                )

                .disableCreateOnMissingCache()

                .transactionAware()

                .build();
    }


    @Bean
    @Override
    public CacheErrorHandler errorHandler() {

        return new RedisCacheErrorHandler();
    }
}
