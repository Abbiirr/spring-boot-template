package com.example.starter.task;

import com.example.starter.StatementCounter;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.auth.enabled=false", "springdoc.api-docs.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TaskStatementCountTest {
    @Autowired MockMvc mvc;
    @Autowired TaskService tasks;
    @Autowired EntityManagerFactory factory;

    @Test
    void requestsUseAFixedNumberOfStatements() throws Exception {
        long id = tasks.create("Statement count 0").id();
        for (int i = 1; i < 30; i++) tasks.create("Statement count " + i);
        assertThat(StatementCounter.count(factory, () -> tasks.create("Statement count"))).as("create").isEqualTo(1);
        assertThat(StatementCounter.count(factory, () -> tasks.get(id))).as("get").isEqualTo(1);
        assertThat(StatementCounter.count(factory, () -> mvc.perform(get("/api/v1/tasks?limit=20&title=COUNT&after=" + (id - 1)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(20)))).as("page").isEqualTo(1);
        assertThat(StatementCounter.count(factory, () -> mvc.perform(put("/api/v1/tasks/" + id).contentType(APPLICATION_JSON)
                .content("{\"title\":\"Changed\"}")).andExpect(status().isOk()))).as("update").isEqualTo(2);
    }
}
