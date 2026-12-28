package com.example.starter.messaging.outbox;

import com.example.starter.Concurrently;
import com.example.starter.MutableClock;
import com.example.starter.StatementCounter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.example.starter.messaging.outbox.OutboxEvent.Status.DEAD;
import static com.example.starter.messaging.outbox.OutboxEvent.Status.PENDING;
import static com.example.starter.messaging.outbox.OutboxEvent.Status.SENDING;
import static com.example.starter.messaging.outbox.OutboxEvent.Status.SENT;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "app.auth.enabled=false", "app.jobs.enabled=false", "app.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=localhost:9092", "spring.kafka.listener.auto-startup=false",
        "outbox.enabled=true", "outbox.initial-delay-ms=3600000"
})
@Import(MutableClock.Configuration.class)
@ActiveProfiles("test")
class OutboxDatabaseTest {
    private static final Duration LEASE_EXPIRED = OutboxStore.LEASE.plusSeconds(1);
    @Autowired TransactionTemplate tx;
    @Autowired TaskSnapshotEnqueuer enqueuer;
    @Autowired OutboxRepository events;
    @Autowired EntityManagerFactory factory;
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;
    @Autowired MeterRegistry meters;
    @Autowired MutableClock clock;
    @Autowired OutboxStore store;

    @BeforeEach
    void prepare() {
        events.deleteAllInBatch();
    }

    private OutboxEvent enqueue(long taskId, String title) {
        tx.executeWithoutResult(status -> enqueuer.enqueue(taskId, title));
        return only(taskId);
    }

    /** Skips earlier attempts, so that a test reaches the limit quickly. */
    private void setAttempts(long taskId, int attempts) {
        tx.executeWithoutResult(status -> entities
                .createQuery("update OutboxEvent e set e.attempts = :attempts where e.taskId = :taskId")
                .setParameter("attempts", attempts).setParameter("taskId", taskId).executeUpdate());
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    private OutboxEvent only(long taskId) {
        List<OutboxEvent> matching = events.findAll().stream().filter(event -> event.taskId() == taskId).toList();
        assertThat(matching).hasSize(1);
        return matching.getFirst();
    }

    @Test
    void enqueueRollsBackWithTheCallersTransaction() {
        tx.executeWithoutResult(status -> {
            enqueuer.enqueue(1, "rollback");
            events.flush();
            status.setRollbackOnly();
        });
        assertThat(events.count()).isZero();
    }

    @Test
    void retriesWithStableIdAndBackoff() {
        UUID id = enqueue(1, "retry").eventId();
        List<UUID> seen = new ArrayList<>();
        OutboxDispatcher dispatcher = new OutboxDispatcher(store, (eventId, taskId, title) -> {
            seen.add(eventId);
            if (seen.size() == 1) throw new IllegalStateException("broker unavailable");
        });
        dispatcher.dispatch();
        OutboxEvent failed = only(1);
        assertThat(failed.status()).isEqualTo(PENDING);
        assertThat(failed.attempts()).isEqualTo(1);
        assertThat(failed.claimToken()).isNull();
        assertThat(failed.nextAttemptAt()).isEqualTo(clock.instant().plusSeconds(2));
        dispatcher.dispatch();
        assertThat(seen).as("not due before the backoff ends").hasSize(1);
        clock.advance(Duration.ofSeconds(5));
        dispatcher.dispatch();
        assertThat(seen).containsExactly(id, id);
        assertThat(only(1).status()).isEqualTo(SENT);
        assertThat(only(1).sentAt()).isNotNull();
    }

    @Test
    void expiredLeaseIsReclaimedAndTheStaleOwnerCannotFinish() {
        enqueue(1, "lease");
        OutboxStore.Claim stale = store.claim();
        assertThat(store.claim()).as("a live lease is exclusive").isNull();
        clock.advance(LEASE_EXPIRED);
        OutboxStore.Claim current = store.claim();
        assertThat(current.eventId()).isEqualTo(stale.eventId());
        assertThat(current.attempts()).isEqualTo(2);
        assertThat(store.sent(stale)).isFalse();
        assertThat(store.failed(stale)).isFalse();
        assertThat(only(1).status()).isEqualTo(SENDING);
        assertThat(store.sent(current)).isTrue();
        assertThat(store.failed(current)).as("a sent event cannot be rescheduled").isFalse();
        assertThat(only(1).status()).isEqualTo(SENT);
    }

    @Test
    void failedAttemptsBecomeDead() {
        enqueue(1, "dead");
        setAttempts(1, OutboxEvent.MAX_ATTEMPTS - 3);
        OutboxDispatcher dispatcher = new OutboxDispatcher(store, (eventId, taskId, title) -> {
            throw new IllegalStateException("broker unavailable");
        });
        for (int i = OutboxEvent.MAX_ATTEMPTS - 2; i <= OutboxEvent.MAX_ATTEMPTS; i++) {
            dispatcher.dispatch();
            assertThat(only(1).attempts()).isEqualTo(i);
            assertThat(only(1).status()).isEqualTo(i < OutboxEvent.MAX_ATTEMPTS ? PENDING : DEAD);
            clock.advance(Duration.ofMinutes(2));
        }
        dispatcher.dispatch();
        assertThat(only(1).attempts()).isEqualTo(OutboxEvent.MAX_ATTEMPTS);
    }

    @Test
    void survivesABrokerOutageOfSeveralHours() {
        UUID id = enqueue(1, "outage").eventId();
        List<UUID> sent = new ArrayList<>();
        AtomicBoolean available = new AtomicBoolean();
        OutboxDispatcher dispatcher = new OutboxDispatcher(store, (eventId, taskId, title) -> {
            if (!available.get()) throw new IllegalStateException("broker unavailable");
            sent.add(eventId);
        });
        for (int minute = 1; minute <= 180; minute++) {
            dispatcher.dispatch();
            clock.advance(Duration.ofMinutes(1));
        }
        assertThat(only(1).status()).isEqualTo(PENDING);
        assertThat(only(1).attempts()).as("the delay never exceeds a minute").isEqualTo(180);
        available.set(true);
        dispatcher.dispatch();
        assertThat(sent).containsExactly(id);
        assertThat(only(1).status()).isEqualTo(SENT);
    }

    @Test
    void onePollSendsTheBacklogButStopsWhenTheBrokerFails() {
        for (int i = 1; i <= 5; i++) enqueue(i, "event " + i);
        List<Long> tried = new ArrayList<>();
        AtomicBoolean available = new AtomicBoolean();
        OutboxDispatcher dispatcher = new OutboxDispatcher(store, (eventId, taskId, title) -> {
            tried.add(taskId);
            if (!available.get()) throw new IllegalStateException("broker unavailable");
        });
        dispatcher.dispatch();
        assertThat(tried).as("the first failure ends the poll").hasSize(1);
        available.set(true);
        clock.advance(Duration.ofMinutes(1));
        dispatcher.dispatch();
        assertThat(tried).hasSize(6);
        assertThat(events.findAll()).hasSize(5).allMatch(event -> event.status() == SENT);
    }

    @Test
    void undeliverableEventIsDeadAtOnceAndDoesNotBlockTheNext() {
        enqueue(1, "undeliverable");
        clock.advance(Duration.ofSeconds(1));
        enqueue(2, "next");
        OutboxDispatcher dispatcher = new OutboxDispatcher(store, (eventId, taskId, title) -> {
            if (taskId == 1) throw new UndeliverableSnapshotException(new IllegalArgumentException("too large"));
        });
        dispatcher.dispatch();
        assertThat(only(1).status()).isEqualTo(DEAD);
        assertThat(only(1).attempts()).isEqualTo(1);
        assertThat(only(1).claimToken()).isNull();
        assertThat(only(2).status()).isEqualTo(SENT);
    }

    @Test
    void metricsShowDeadEventsAndTheDocumentedReplaySendsThem() {
        UUID id = enqueue(1, "replay").eventId();
        clock.advance(Duration.ofSeconds(1));
        enqueue(2, "waiting");
        OutboxStore.Claim claim = store.claim();
        store.undeliverable(claim);
        assertThat(gauge("outbox.events.dead")).isEqualTo(1);
        assertThat(gauge("outbox.events.pending")).isEqualTo(1);

        // Keep this statement identical to docs/outbox.md.
        int replayed = jdbc.update(
                "UPDATE task_snapshot_outbox SET status = 'PENDING', attempts = 0 WHERE status = 'DEAD'");

        assertThat(replayed).isEqualTo(1);
        assertThat(gauge("outbox.events.dead")).isZero();
        List<UUID> sent = new ArrayList<>();
        new OutboxDispatcher(store, (eventId, taskId, title) -> sent.add(eventId)).dispatch();
        assertThat(sent).as("the replay keeps the event ID").hasSize(2).contains(id);
    }

    @Test
    void crashDuringTheFinalAttemptBecomesDead() {
        enqueue(1, "crash");
        setAttempts(1, OutboxEvent.MAX_ATTEMPTS - 3);
        clock.advance(Duration.ofSeconds(1));
        enqueue(2, "next");
        for (int i = OutboxEvent.MAX_ATTEMPTS - 2; i <= OutboxEvent.MAX_ATTEMPTS; i++) {
            OutboxStore.Claim claim = store.claim();
            assertThat(claim.taskId()).as("the oldest event comes first").isEqualTo(1);
            assertThat(claim.attempts()).isEqualTo(i);
            clock.advance(LEASE_EXPIRED);
        }
        // The abandoned event does not block the queue.
        assertThat(store.claim().taskId()).isEqualTo(2);
        assertThat(only(1).status()).isEqualTo(DEAD);
    }

    @Test
    void claimCostDoesNotGrowWithTheBacklog() throws Exception {
        assertThat(StatementCounter.count(factory, store::claim)).as("idle").isEqualTo(2);
        for (int i = 0; i < 30; i++) enqueue(i, "event " + i);
        assertThat(StatementCounter.count(factory, store::claim)).as("backlog").isEqualTo(4);
    }

    @Test
    void competingDispatchersClaimEachEventOnce() throws Exception {
        for (int i = 0; i < 24; i++) enqueue(i, "event " + i);
        Callable<List<OutboxStore.Claim>> drain = () -> {
            List<OutboxStore.Claim> claims = new ArrayList<>();
            for (OutboxStore.Claim claim = store.claim(); claim != null; claim = store.claim()) claims.add(claim);
            return claims;
        };
        List<OutboxStore.Claim> claimed = new ArrayList<>();
        // A dispatcher that loses every candidate returns early, so drain until nothing is left.
        while (claimed.size() < 24) {
            List<OutboxStore.Claim> round = Concurrently.run(Collections.nCopies(6, drain)).stream()
                    .flatMap(List::stream).toList();
            assertThat(round).isNotEmpty();
            claimed.addAll(round);
        }
        assertThat(claimed).hasSize(24).allMatch(claim -> claim.attempts() == 1);
        assertThat(claimed.stream().map(OutboxStore.Claim::eventId).distinct()).hasSize(24);
        assertThat(claimed).allMatch(store::sent);
        assertThat(events.findAll()).allMatch(event -> event.status() == SENT && event.attempts() == 1);
    }
}
