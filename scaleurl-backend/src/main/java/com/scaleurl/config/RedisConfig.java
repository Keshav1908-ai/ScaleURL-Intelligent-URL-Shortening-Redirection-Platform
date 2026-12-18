package com.scaleurl.config;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Lua scripts executed atomically inside Redis. Connection settings (host,
 * port, timeouts) come from spring.data.redis.* in application.yml.
 */
@Configuration
public class RedisConfig {

    /**
     * Version-guarded cache write.
     * KEYS[1] = cache key; ARGV[1] = version; ARGV[2] = TTL millis; ARGV[3..] = hash field/value pairs.
     * Writes only if the key is absent or holds an older version, so a slow
     * reader can never overwrite a newer value written after an update.
     * Returns 1 if written, 0 if a same-or-newer version was already cached.
     */
    @Bean
    public RedisScript<Long> cacheWriteIfNewerScript() {
        return new DefaultRedisScript<>("""
                local current = redis.call('HGET', KEYS[1], 'v')
                if current and tonumber(current) >= tonumber(ARGV[1]) then
                    return 0
                end
                redis.call('DEL', KEYS[1])
                local fields = {}
                for i = 3, #ARGV do
                    fields[#fields + 1] = ARGV[i]
                end
                redis.call('HSET', KEYS[1], unpack(fields))
                redis.call('PEXPIRE', KEYS[1], ARGV[2])
                return 1
                """, Long.class);
    }

    /**
     * Sliding-window-counter rate limiter (weighted current + previous fixed window).
     * KEYS[1] = current window key, KEYS[2] = previous window key.
     * ARGV[1] = limit, ARGV[2] = window millis, ARGV[3] = elapsed millis in current window.
     * Returns {allowed (0/1), current window count, previous window count}.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Bean
    public RedisScript<List> rateLimitScript() {
        return new DefaultRedisScript<>("""
                local limit = tonumber(ARGV[1])
                local window = tonumber(ARGV[2])
                local elapsed = tonumber(ARGV[3])
                local current = tonumber(redis.call('GET', KEYS[1]) or '0')
                local previous = tonumber(redis.call('GET', KEYS[2]) or '0')
                local estimated = previous * ((window - elapsed) / window) + current
                if estimated + 1 > limit then
                    return {0, current, previous}
                end
                current = redis.call('INCR', KEYS[1])
                if current == 1 then
                    redis.call('PEXPIRE', KEYS[1], window * 2)
                end
                return {1, current, previous}
                """, List.class);
    }
}
