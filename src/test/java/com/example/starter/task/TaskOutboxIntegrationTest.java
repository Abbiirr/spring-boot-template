package com.example.starter.task;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.auth.enabled=false", "app.jobs.enabled=false", "app.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=localhost:9092", "spring.kafka.listener.auto-startup=false",
        "outbox.enabled=true", "outbox.initial-delay-ms=3600000"
})
@ActiveProfiles("test")
class TaskOutboxIntegrationTest {
    @Autowired TaskService tasks;
    @Autowired EntityManager entities;
    @Autowired TransactionTemplate tx;

    @Test
    void taskChangesEnqueueSnapshotsAndRollbackTogether() {
        long id = tasks.create("before").id();
        tasks.update(id, "after");
        tx.executeWithoutResult(status -> {
            tasks.update(id, "rolled back");
            status.setRollbackOnly();
        });
        assertThat(entities.createQuery("select e.title from OutboxEvent e where e.taskId = :id order by e.createdAt",
                String.class).setParameter("id", id).getResultList()).containsExactly("before", "after");
        assertThat(tasks.get(id).title()).isEqualTo("after");
    }
}
