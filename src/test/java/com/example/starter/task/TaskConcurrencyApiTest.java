package com.example.starter.task;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.auth.enabled=false", "springdoc.api-docs.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TaskConcurrencyApiTest {
    @Autowired MockMvc mvc;

    @Test
    void staleConditionalUpdateIsRejected() throws Exception {
        MvcResult created = mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"Original\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(0))
                .andExpect(header().string("ETag", "\"0\"")).andReturn();
        String location = created.getResponse().getHeader("Location");
        mvc.perform(put(location).header("If-Match", "\"0\"").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"Updated\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(header().string("ETag", "\"1\""));
        mvc.perform(put(location).header("If-Match", "\"0\"").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"Stale\"}"))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(get(location)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated"))
                .andExpect(header().string("ETag", "\"1\""));
        mvc.perform(put(location).contentType(APPLICATION_JSON).content("{\"title\":\"Unconditional\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
    }
}
