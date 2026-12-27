package com.example.starter.common.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class InfrastructureConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "app.cache.tasks.enabled", havingValue = "true")
    @Import(RedisAutoConfiguration.class)
    static class RedisConfiguration {
        @Bean
        static BeanFactoryPostProcessor validateRedisConfiguration(Environment environment) {
            return factory -> {
                if (!StringUtils.hasText(environment.getProperty("spring.data.redis.host"))
                        && !StringUtils.hasText(environment.getProperty("spring.data.redis.url"))) {
                    throw new IllegalStateException("Redis host or URL is required when the task cache is enabled");
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
    @Import(KafkaAutoConfiguration.class)
    static class KafkaConfiguration {
        @Bean
        static BeanFactoryPostProcessor validateKafkaConfiguration(Environment environment) {
            return factory -> {
                List<String> servers = Binder.get(environment)
                        .bind("spring.kafka.bootstrap-servers", Bindable.listOf(String.class))
                        .orElse(List.of());
                if (servers.isEmpty() || servers.stream().anyMatch(server -> !StringUtils.hasText(server))) {
                    throw new IllegalStateException("Kafka bootstrap servers are required when Kafka is enabled");
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "app.rabbit.enabled", havingValue = "true")
    @Import(RabbitAutoConfiguration.class)
    static class RabbitConfiguration {
        @Bean
        static BeanFactoryPostProcessor validateRabbitConfiguration(Environment environment) {
            return factory -> {
                boolean hasAddress = StringUtils.hasText(environment.getProperty("spring.rabbitmq.host"))
                        || StringUtils.hasText(environment.getProperty("spring.rabbitmq.addresses"));
                if (!hasAddress || !StringUtils.hasText(environment.getProperty("spring.rabbitmq.username"))
                        || !StringUtils.hasText(environment.getProperty("spring.rabbitmq.password"))) {
                    throw new IllegalStateException("RabbitMQ host or addresses, username and password are required when RabbitMQ is enabled");
                }
            };
        }
    }
}
