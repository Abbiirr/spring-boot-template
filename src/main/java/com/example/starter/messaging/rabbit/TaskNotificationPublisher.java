package com.example.starter.messaging.rabbit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Service
@ConditionalOnProperty(name = "app.rabbit.enabled", havingValue = "true")
class TaskNotificationPublisher {
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;

    TaskNotificationPublisher(RabbitTemplate rabbit, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.mapper = mapper;
    }

    void publish(TaskNotification event) {
        try {
            var correlation = new CorrelationData(event.eventId().toString());
            var message = MessageBuilder.withBody(mapper.writeValueAsBytes(event))
                    .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                    .setMessageId(event.eventId().toString())
                    .setDeliveryMode(org.springframework.amqp.core.MessageDeliveryMode.PERSISTENT)
                    .build();
            rabbit.send(RabbitConfiguration.EXCHANGE, RabbitConfiguration.ROUTING, message, correlation);
            var confirm = correlation.getFuture().get(10, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new IllegalStateException("Broker rejected notification");
            }
            if (correlation.getReturned() != null) {
                throw new IllegalStateException("Notification was unroutable");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted awaiting notification confirmation", e);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot encode notification", e);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException("Notification confirmation unavailable", e);
        }
    }
}
