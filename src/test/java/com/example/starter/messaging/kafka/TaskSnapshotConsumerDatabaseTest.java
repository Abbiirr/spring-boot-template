package com.example.starter.messaging.kafka;

import com.example.starter.Concurrently;
import com.example.starter.StatementCounter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** Calls the listener directly, so it needs the database but no broker. */
@SpringBootTest(properties = "app.auth.enabled=false")
@ActiveProfiles("test")
class TaskSnapshotConsumerDatabaseTest {
    @Autowired SnapshotAuditRepository audits;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;
    @Autowired EntityManagerFactory factory;
    private TaskSnapshotConsumer consumer;

    @BeforeEach
    void create() {
        consumer = new TaskSnapshotConsumer(json, audits, clock);
    }

    private void deliver(TaskSnapshotEvent event) throws Exception {
        consumer.consume(json.writeValueAsString(event));
    }

    @Test
    void identicalRedeliveryIsAcceptedAndConflictingReuseIsRejected() throws Exception {
        // Text outside the basic plane must survive the round trip on every database.
        TaskSnapshotEvent event = new TaskSnapshotEvent(UUID.randomUUID(), 7, "Überprüfung 検査 🚀");
        assertThat(StatementCounter.count(factory, () -> deliver(event))).as("first delivery").isEqualTo(1);
        assertThat(StatementCounter.count(factory, () -> deliver(event))).as("redelivery").isEqualTo(2);
        assertThat(audits.findById(event.eventId()).orElseThrow().event()).isEqualTo(event);
        // Compared in Java, so a case-insensitive database collation cannot hide the difference.
        assertThatIllegalArgumentException().isThrownBy(() ->
                deliver(new TaskSnapshotEvent(event.eventId(), 7, "überprüfung 検査 🚀")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                deliver(new TaskSnapshotEvent(event.eventId(), 8, event.title())));
        assertThat(audits.findById(event.eventId()).orElseThrow().event()).isEqualTo(event);
    }

    @Test
    void concurrentConflictingDeliveriesRecordExactlyOne() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID id = UUID.randomUUID();
            List<Callable<Boolean>> deliveries = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                TaskSnapshotEvent event = new TaskSnapshotEvent(id, i, "Task " + i);
                deliveries.add(() -> {
                    try {
                        deliver(event);
                        return true;
                    } catch (IllegalArgumentException conflict) {
                        return false;
                    }
                });
            }
            List<Boolean> accepted = Concurrently.run(deliveries);
            assertThat(accepted).containsOnlyOnce(true);
            assertThat(audits.findById(id).orElseThrow().event().taskId()).isEqualTo(accepted.indexOf(true) + 1);
        }
    }
}
