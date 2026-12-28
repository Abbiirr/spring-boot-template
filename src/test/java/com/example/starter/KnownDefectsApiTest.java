package com.example.starter;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.auth.enabled=false", "app.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=localhost:9092", "spring.kafka.listener.auto-startup=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KnownDefectsApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean KafkaTemplate<Object, Object> kafka;

    private String create(String title) throws Exception {
        return mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
    }

    @Test
    void everyLoserOfAConditionalRaceGets412() throws Exception {
        String location = create("race");
        for (int round = 0; round < 10; round++) {
            String tag = mvc.perform(get(location)).andReturn().getResponse().getHeader("ETag");
            List<Callable<Integer>> puts = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String body = "{\"title\":\"race " + round + "-" + i + "\"}";
                puts.add(() -> mvc.perform(put(location).header("If-Match", tag).contentType(APPLICATION_JSON).content(body))
                        .andReturn().getResponse().getStatus());
            }
            List<Integer> results = Concurrently.run(puts);
            assertThat(Collections.frequency(results, 200)).as("%s", results).isEqualTo(1);
            assertThat(Collections.frequency(results, 412)).as("%s", results).isEqualTo(7);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u2003\u2003", "\u001c", "nul\u0000byte"})
    void rejectsTitlesThatCannotBeStoredAsText(String title) throws Exception {
        mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsNulInFilter() throws Exception {
        mvc.perform(get("/api/v1/tasks").param("title", "\u0000")).andExpect(status().isBadRequest());
    }

    @Test
    void unavailableBrokerReturns503() throws Exception {
        when(kafka.send(anyString(), any(), any())).thenThrow(new KafkaException("Send failed"));
        mvc.perform(post(create("snapshot") + "/snapshot").contentType(APPLICATION_JSON)
                .content("{\"eventId\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isServiceUnavailable());
    }
}
