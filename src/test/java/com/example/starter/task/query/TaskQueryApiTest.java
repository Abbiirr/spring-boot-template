package com.example.starter.task.query;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.auth.enabled=false", "springdoc.api-docs.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TaskQueryApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private long insert(String title) {
        return jdbc.sql("INSERT INTO tasks (title) VALUES (:title) RETURNING id")
                .param("title", title).query(Long.class).single();
    }

    @Test
    void pagesInIdOrderWithExclusiveCursor() throws Exception {
        String prefix = UUID.randomUUID().toString();
        long first = insert(prefix + " first");
        long second = insert(prefix + " second");
        long third = insert(prefix + " third");

        mvc.perform(get("/api/v1/tasks").param("title", prefix).param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(first))
                .andExpect(jsonPath("$.items[1].id").value(second))
                .andExpect(jsonPath("$.nextAfter").value(second));

        mvc.perform(get("/api/v1/tasks").param("title", prefix)
                        .param("after", Long.toString(second)).param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(third))
                .andExpect(jsonPath("$.nextAfter").doesNotExist());
    }

    @Test
    void filterTreatsWildcardsAndQuotesAsLiteralText() throws Exception {
        String prefix = UUID.randomUUID().toString();
        String title = prefix + " A%_!' OR 1=1";
        insert(title);
        insert(prefix + " Axyz");
        mvc.perform(get("/api/v1/tasks").param("title", prefix + " a%_!'"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value(title));
    }

    @Test
    void rejectsOutOfRangeParameters() throws Exception {
        mvc.perform(get("/api/v1/tasks").param("limit", "101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/tasks").param("limit", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/tasks").param("after", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/tasks").param("title", "x".repeat(121))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/tasks").param("after", "bad")).andExpect(status().isBadRequest());
    }
}
