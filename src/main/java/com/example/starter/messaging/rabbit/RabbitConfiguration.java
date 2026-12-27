package com.example.starter.messaging.rabbit;

import org.springframework.amqp.core.*;
import org.springframework.boot.autoconfigure.amqp.RabbitTemplateCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "app.rabbit.enabled", havingValue = "true")
class RabbitConfiguration {
    static final String EXCHANGE = "tasks.events";
    static final String ROUTING = "task.notification";
    static final String QUEUE = "tasks.notifications";
    static final String DEAD_EXCHANGE = "tasks.notifications.dead";
    static final String DEAD_QUEUE = "tasks.notifications.dlq";

    @Bean DirectExchange taskEvents() { return new DirectExchange(EXCHANGE, true, false); }
    @Bean DirectExchange taskDeadEvents() { return new DirectExchange(DEAD_EXCHANGE, true, false); }
    @Bean Queue taskNotifications() {
        return QueueBuilder.durable(QUEUE).deadLetterExchange(DEAD_EXCHANGE)
                .deadLetterRoutingKey(ROUTING).build();
    }
    @Bean Queue taskDeadLetters() { return QueueBuilder.durable(DEAD_QUEUE).build(); }
    @Bean Binding taskBinding() {
        return BindingBuilder.bind(taskNotifications()).to(taskEvents()).with(ROUTING);
    }
    @Bean Binding taskDeadBinding() {
        return BindingBuilder.bind(taskDeadLetters()).to(taskDeadEvents()).with(ROUTING);
    }
    @Bean RabbitTemplateCustomizer mandatoryTaskPublishing() {
        return template -> template.setMandatory(true);
    }
}
