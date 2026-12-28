package com.example.starter.task;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "app.cache.tasks.enabled", havingValue = "true")
class RedisTaskCache implements TaskCache {
    private static final Logger log = LoggerFactory.getLogger(RedisTaskCache.class);
    private static final DefaultRedisScript<Long> PUT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) == ARGV[1] then
                redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
                return 1
            end
            return 0
            """, Long.class);
    private static final DefaultRedisScript<Long> EVICT = new DefaultRedisScript<>("""
            redis.call('SET', KEYS[2], ARGV[1], 'PX', ARGV[2])
            redis.call('DEL', KEYS[1])
            return 1
            """, Long.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Duration ttl;

    RedisTaskCache(StringRedisTemplate redis, ObjectMapper mapper,
                   @Value("${app.cache.tasks.ttl:5m}") Duration ttl) {
        if (ttl.toMillis() < 1) throw new IllegalArgumentException("Task cache TTL must be at least 1ms");
        this.redis = redis;
        this.mapper = mapper;
        this.ttl = ttl;
    }

    private String key(long id) {
        return "starter:tasks:v2:{" + id + "}";
    }

    private List<String> keys(long id) {
        return List.of(key(id), key(id) + ":generation");
    }

    @Override
    public Optional<TaskResponse> get(long id) {
        try {
            String value = redis.opsForValue().get(key(id));
            if (value == null) return Optional.empty();
            TaskResponse task = mapper.readValue(value, TaskResponse.class);
            if (task == null || task.id() != id || task.title() == null || task.version() < 0) return Optional.empty();
            return Optional.of(task);
        } catch (RuntimeException | JsonProcessingException ex) {
            log.warn("Task cache read failed for id {} ({})", id, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public Optional<String> generation(long id) {
        try {
            String generationKey = key(id) + ":generation";
            redis.opsForValue().setIfAbsent(generationKey, UUID.randomUUID().toString(), ttl);
            return Optional.ofNullable(redis.opsForValue().get(generationKey));
        } catch (RuntimeException ex) {
            log.warn("Task cache generation failed for id {} ({})", id, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public void put(TaskResponse task, String generation) {
        try {
            redis.execute(PUT, keys(task.id()), generation, mapper.writeValueAsString(task),
                    Long.toString(ttl.toMillis()));
        } catch (RuntimeException | JsonProcessingException ex) {
            log.warn("Task cache write failed for id {} ({})", task.id(), ex.getClass().getSimpleName());
        }
    }

    @Override
    public void evict(long id) {
        try {
            redis.execute(EVICT, keys(id), UUID.randomUUID().toString(), Long.toString(ttl.toMillis()));
        } catch (RuntimeException ex) {
            log.warn("Task cache eviction failed for id {} ({})", id, ex.getClass().getSimpleName());
        }
    }
}
