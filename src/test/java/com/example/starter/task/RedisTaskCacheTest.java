package com.example.starter.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RedisTaskCacheTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RedisTaskCache cache = new RedisTaskCache(redis, new ObjectMapper(), Duration.ofMinutes(5));

    @BeforeEach
    void setup() {
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    void readsValidValue() {
        when(values.get("starter:tasks:v2:{7}")).thenReturn("{\"id\":7,\"title\":\"Task\",\"version\":0}");
        assertEquals(new TaskResponse(7, "Task"), cache.get(7).orElseThrow());
    }

    @Test
    void ignoresMalformedOrMismatchedValues() {
        when(values.get("starter:tasks:v2:{7}")).thenReturn("{", "{\"id\":8,\"title\":\"wrong\"}");
        assertTrue(cache.get(7).isEmpty());
        assertTrue(cache.get(7).isEmpty());
    }

    @Test
    void redisFailureDoesNotPropagate() {
        when(values.get("starter:tasks:v2:{7}")).thenThrow(new IllegalStateException("unavailable"));
        assertTrue(cache.get(7).isEmpty());
        doThrow(new IllegalStateException("unavailable")).when(redis).opsForValue();
        assertTrue(cache.generation(7).isEmpty());
    }

    @Test
    void rejectsNonPositiveTtl() {
        assertThrows(IllegalArgumentException.class, () -> new RedisTaskCache(redis, new ObjectMapper(), Duration.ZERO));
    }
}
