package com.example.starter;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.auth.enabled=true",
        "app.auth.issuer=https://issuer.example",
        "app.auth.jwks=http://127.0.0.1:1/keys",
        "app.auth.audience=tasks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityDefaultsTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void documentationIsDisabledByDefaultWhileApiIsProtected() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/tasks/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void optionalInfrastructureIsAbsentByDefault() {
        assertThat(context.getBeanNamesForType(RedisConnectionFactory.class)).isEmpty();
        assertThat(context.getBeanNamesForType(KafkaTemplate.class)).isEmpty();
        assertThat(context.getBeanNamesForType(RabbitTemplate.class)).isEmpty();
        assertThat(context.containsBean("taskSnapshotScheduler")).isFalse();
        assertThat(context.containsBean("redisTaskCache")).isFalse();
    }
}
