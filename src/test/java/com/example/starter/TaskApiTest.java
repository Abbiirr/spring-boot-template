package com.example.starter;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.http.MediaType.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.auth.enabled=false", "springdoc.api-docs.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TaskApiTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void disabledCacheDoesNotRegisterRedisTaskCache() {
        org.junit.jupiter.api.Assertions.assertFalse(context.containsBean("redisTaskCache"));
    }

    @Test
    void updatedTaskCanBeRead() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"Original\"}"))
                .andExpect(status().isCreated()).andReturn();
        String location = result.getResponse().getHeader("Location");
        mvc.perform(put(location).contentType(APPLICATION_JSON).content("{\"title\":\" Updated \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated"));
        mvc.perform(get(location)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated"));
        mvc.perform(put("/api/v1/tasks/99999").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"Missing\"}"))
                .andExpect(status().isNotFound());
    }


    @Test
    void disabledDocsAreUnavailable() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void rejectsMalformedJson() throws Exception {
        mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void createdTaskCanBeReadAtItsLocation() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"  First task  \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andReturn();
        mvc.perform(get(result.getResponse().getHeader("Location")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("First task"));
    }

    @Test
    void rejectsBlankTitles() throws Exception {
        mvc.perform(post("/api/v1/tasks").contentType(APPLICATION_JSON)
                        .content("{\"title\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("title"))
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON));
    }

    @Test
    void reportsMissingTask() throws Exception {
        mvc.perform(get("/api/v1/tasks/99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Task not found"));
    }
}
