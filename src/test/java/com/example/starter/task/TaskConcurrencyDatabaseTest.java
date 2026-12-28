package com.example.starter.task;

import com.example.starter.Concurrently;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.auth.enabled=false")
@ActiveProfiles("test")
class TaskConcurrencyDatabaseTest {
    private static final int WRITERS = 8;
    @Autowired TaskService tasks;

    @Test
    void oneOfManySimultaneousConditionalUpdatesSucceeds() throws Exception {
        long id = tasks.create("race").id();
        for (int round = 0; round < 10; round++) {
            String current = TaskEtags.of(tasks.get(id).version());
            List<HttpStatusCode> results = update(id, current);
            assertThat(Collections.frequency(results, HttpStatus.OK)).as("%s", results).isEqualTo(1);
            assertThat(Collections.frequency(results, HttpStatus.PRECONDITION_FAILED)).as("%s", results).isEqualTo(WRITERS - 1);
            assertThat(tasks.get(id).version()).isEqualTo(round + 1);
        }
    }

    @Test
    void simultaneousUnconditionalUpdatesNeverLoseAnUpdateSilently() throws Exception {
        long id = tasks.create("race").id();
        for (int round = 0; round < 10; round++) {
            long before = tasks.get(id).version();
            List<HttpStatusCode> results = update(id, null);
            assertThat(results).contains(HttpStatus.OK).isSubsetOf(HttpStatus.OK, HttpStatus.CONFLICT);
            assertThat(tasks.get(id).version() - before).isEqualTo(Collections.frequency(results, HttpStatus.OK));
        }
    }

    private List<HttpStatusCode> update(long id, String ifMatch) throws Exception {
        List<Callable<HttpStatusCode>> updates = new ArrayList<>();
        for (int i = 0; i < WRITERS; i++) {
            String title = "race " + ifMatch + i + System.nanoTime();
            updates.add(() -> {
                try {
                    tasks.update(id, title, ifMatch);
                    return HttpStatus.OK;
                } catch (ResponseStatusException rejected) {
                    return rejected.getStatusCode();
                }
            });
        }
        return Concurrently.run(updates);
    }
}
