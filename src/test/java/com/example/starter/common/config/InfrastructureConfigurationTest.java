package com.example.starter.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.amqp.RabbitProperties;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class InfrastructureConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(InfrastructureConfiguration.class);

    @Test
    void infrastructureIsAbsentByDefault() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(RedisConnectionFactory.class);
            assertThat(context).doesNotHaveBean(StringRedisTemplate.class);
            assertThat(context).doesNotHaveBean(KafkaTemplate.class);
            assertThat(context).doesNotHaveBean(RabbitTemplate.class);
        });
    }

    @Test
    void enabledInfrastructureRequiresEndpointsAndRabbitCredentials() {
        runner.withPropertyValues("app.cache.tasks.enabled=true").run(context ->
                assertThat(context).hasFailed());
        runner.withPropertyValues("app.kafka.enabled=true").run(context ->
                assertThat(context).hasFailed());
        runner.withPropertyValues("app.rabbit.enabled=true", "spring.rabbitmq.host=rabbit.example.com")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void enabledInfrastructureRegistersClientsWithoutConnecting() {
        runner.withPropertyValues(
                "app.cache.tasks.enabled=true",
                "app.kafka.enabled=true",
                "app.rabbit.enabled=true",
                "spring.data.redis.host=redis.example.com",
                "spring.kafka.bootstrap-servers=kafka.example.com:9092",
                "spring.rabbitmq.host=rabbit.example.com",
                "spring.rabbitmq.username=example",
                "spring.rabbitmq.password=test-only"
        ).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(RedisConnectionFactory.class);
            assertThat(context).hasSingleBean(StringRedisTemplate.class);
            assertThat(context).hasSingleBean(KafkaTemplate.class);
            assertThat(context).hasSingleBean(RabbitTemplate.class);
            RabbitProperties rabbit = context.getBean(RabbitProperties.class);
            assertThat(rabbit.getPublisherConfirmType().name()).isEqualTo("CORRELATED");
            assertThat(rabbit.isPublisherReturns()).isTrue();
            KafkaProperties kafka = context.getBean(KafkaProperties.class);
            assertThat(kafka.getProducer().getKeySerializer().getName())
                    .isEqualTo("org.apache.kafka.common.serialization.StringSerializer");
            assertThat(kafka.getConsumer().getValueDeserializer().getName())
                    .isEqualTo("org.apache.kafka.common.serialization.StringDeserializer");
            assertThat(kafka.getProducer().getProperties()).containsEntry("enable.idempotence", "true");
        });
    }
}
