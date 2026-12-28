package com.example.starter.task.query;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.auth.enabled=false", "springdoc.api-docs.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TaskQueryApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private long insert(String title) throws Exception {
        MockHttpServletResponse response = mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).get("id").asLong();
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
    void filterTreatsPatternCharactersAsLiteralText() throws Exception {
        String prefix = UUID.randomUUID().toString();
        // These characters are LIKE wildcards or escapes on at least one supported database.
        String title = prefix + " A%_![x]\\^' OR 1=1";
        long id = insert(title);
        insert(prefix + " Axyz");
        for (String filter : new String[]{" a%_!", "[x]", "\\^'", " A%_![X]\\^' or 1=1"}) {
            mvc.perform(get("/api/v1/tasks").param("title", filter).param("after", Long.toString(id - 1)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].title").value(title));
        }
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
