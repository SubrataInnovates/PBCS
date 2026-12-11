
package com.pbcs.cardservice.config;

import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.SimpleCacheErrorHandler;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class RedisCacheErrorHandler
        extends SimpleCacheErrorHandler {

    // Handle cache read failure

    @Override
    public void handleCacheGetError(
            RuntimeException exception,
            Cache cache,
            Object key) {

        if (isRecoverable(cache, exception)) {

            log.warn(
                "Cache GET failed. Falling back to MySQL. "
                + "Cache: {}, Error: {}",
                cache.getName(),
                exception.getClass().getSimpleName()
            );

            return;
        }

        throw exception;
    }


    // Handle cache write failure

    @Override
    public void handleCachePutError(
            RuntimeException exception,
            Cache cache,
            Object key,
            Object value) {

        if (isRecoverable(cache, exception)) {

            log.warn(
                "Cache PUT failed. Skipping cache update. "
                + "Cache: {}, Error: {}",
                cache.getName(),
                exception.getClass().getSimpleName()
            );

            return;
        }

        throw exception;
    }


    // Identify recoverable cache failures

    private boolean isRecoverable(
            Cache cache,
            RuntimeException exception) {

        return RedisCacheConfig.TRANSACTION_DETAILS
                .equals(cache.getName())

                && (
                    exception instanceof
                        RedisConnectionFailureException

                    || exception instanceof
                        QueryTimeoutException
                );
    }
}
