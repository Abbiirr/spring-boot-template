package com.example.starter.saga;

import com.example.starter.Concurrently;
import com.example.starter.MutableClock;
import com.example.starter.StatementCounter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.auth.enabled=false", "app.saga.enabled=true", "app.saga.poll-enabled=false"})
@AutoConfigureMockMvc
@Import(MutableClock.Configuration.class)
@ActiveProfiles("test")
class SagaDatabaseTest {
    @Autowired SagaService service;
    @Autowired SagaSteps steps;
    @Autowired SagaOrderRepository orders;
    @Autowired SagaInventoryRepository inventory;
    @Autowired SagaCreditRepository credit;
    @Autowired SagaReservationRepository reservations;
    @Autowired SagaLedgerRepository ledger;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManagerFactory factory;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    private SagaWorker worker;
    private String sku;

    @BeforeEach
    void prepare() {
        // The database is disposable. The worker polls globally, so start without outstanding orders.
        ledger.deleteAllInBatch();
        reservations.deleteAllInBatch();
        orders.deleteAllInBatch();
        inventory.deleteAllInBatch();
        credit.deleteAllInBatch();
        sku = "test-" + UUID.randomUUID();
        inventory.save(new SagaInventory(sku, 10));
        credit.save(new SagaCredit(1000));
        worker = newWorker();
    }

    private SagaWorker newWorker() {
        return new SagaWorker(orders, steps, clock, transactions);
    }

    @Test
    void apiDeduplicatesAndRejectsConflictingReuse() throws Exception {
        UUID requestId = UUID.randomUUID();
        String body = json.writeValueAsString(new CreateOrder(requestId, sku, 2));
        MvcResult response = mvc.perform(post("/api/v1/orders").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andReturn();
        UUID id = UUID.fromString(json.readTree(response.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(post("/api/v1/orders").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(id.toString()));
        mvc.perform(post("/api/v1/orders").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new CreateOrder(requestId, sku, 3))))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/orders/{id}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSING")).andExpect(jsonPath("$.step").value("RESERVE"));
        finish(id, "COMPLETED");
        assertState(8, 800);
        assertLedger(id, 1, 0);
    }

    @Test
    void insufficientCreditReleasesReservationWithoutCharging() {
        credit.save(new SagaCredit(50));
        UUID id = create(2);
        worker.tick();
        assertThat(service.get(id).step()).isEqualTo("CHARGE");
        assertState(8, 50);
        finish(id, "FAILED");
        assertThat(service.get(id).lastError()).isEqualTo("Insufficient demo credit");
        assertState(10, 50);
        assertThat(reservations.existsById(id)).isFalse();
        assertLedger(id, 0, 0);
    }

    @Test
    void insufficientInventoryFailsWithoutChangingCredit() {
        UUID id = create(11);
        finish(id, "FAILED");
        assertState(10, 1000);
        assertThat(reservations.existsById(id)).isFalse();
        assertLedger(id, 0, 0);
    }

    @Test
    void cancellationBeforeReservationNeedsNoCompensation() {
        UUID id = create(2);
        assertThat(service.cancel(id).status()).isEqualTo("CANCELLED");
        worker.tick();
        assertState(10, 1000);
    }

    @Test
    void cancellationBeforeChargeReleasesWithoutRefund() {
        UUID id = create(2);
        worker.tick();
        service.cancel(id);
        finish(id, "CANCELLED");
        assertState(10, 1000);
        assertLedger(id, 0, 0);
    }

    @Test
    void cancellationRefundsAndReleasesExactlyOnce() throws Exception {
        UUID id = create(3);
        finish(id, "COMPLETED");
        mvc.perform(post("/api/v1/orders/{id}/cancel", id)).andExpect(status().isAccepted());
        service.cancel(id);
        finish(id, "CANCELLED");
        service.cancel(id);
        worker.tick();
        assertState(10, 1000);
        assertThat(reservations.existsById(id)).isFalse();
        assertLedger(id, 1, 1);
    }

    @Test
    void concurrentCreatesShareOneOrderAndCompetingWorkersResumeIt() throws Exception {
        CreateOrder request = new CreateOrder(UUID.randomUUID(), sku, 2);
        Callable<UUID> create = () -> service.create(request).id();
        List<UUID> ids = Concurrently.run(Collections.nCopies(6, create));
        assertThat(ids.stream().distinct()).hasSize(1);
        assertThat(orders.count()).isEqualTo(1);
        UUID id = ids.getFirst();
        worker.tick();
        assertThat(service.get(id).step()).isEqualTo("CHARGE");
        // A new worker resumes using only committed database state.
        runWorkers(id, "COMPLETED");
        assertState(8, 800);
        assertLedger(id, 1, 0);
    }

    @Test
    void stepCostDoesNotGrowWithTheBacklog() throws Exception {
        for (int i = 0; i < 10; i++) create(1);
        // Find candidates, lock one, lock and update stock, insert the reservation and update the order.
        assertThat(StatementCounter.count(factory, worker::tick)).isEqualTo(6);
        assertThat(reservations.count()).isEqualTo(1);
    }

    @Test
    void competingOrdersNeverOversellOrOverdraw() throws Exception {
        credit.save(new SagaCredit(700));
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 12; i++) ids.add(create(1));
        for (int round = 0; round < 60 && hasActiveOrders(); round++) tickConcurrently();
        assertThat(hasActiveOrders()).isFalse();
        // Stock allows 10 and credit allows 7. Compensation returns stock, so exactly 7 orders complete.
        List<UUID> completed = ids.stream().filter(id -> service.get(id).status().equals("COMPLETED")).toList();
        assertThat(completed).hasSize(7);
        assertThat(ids.stream().map(id -> service.get(id).status()).distinct())
                .containsExactlyInAnyOrder("COMPLETED", "FAILED");
        assertState(3, 0);
        assertThat(reservations.count()).isEqualTo(7);
        assertThat(ledger.count()).isEqualTo(7);
    }

    @Test
    void cancellationRacingWithWorkersLeavesConsistentBalances() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID id = create(1);
            for (int i = 0; i < round % 4; i++) worker.tick();
            List<Callable<Void>> actions = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                SagaWorker other = newWorker();
                actions.add(() -> { other.tick(); return null; });
            }
            actions.add(() -> { service.cancel(id); return null; });
            Concurrently.run(actions);
            finish(id, "CANCELLED");
            assertState(10, 1000);
            assertThat(reservations.existsById(id)).isFalse();
            boolean charged = ledger.existsByOrderIdAndEntryType(id, SagaLedgerEntry.Type.CHARGE);
            assertLedger(id, charged ? 1 : 0, charged ? 1 : 0);
        }
    }

    @Test
    void failedStepRollsBackCompletelyAndRequiresManualReview() {
        UUID id = create(1);
        finish(id, "COMPLETED");
        // A refund entry already exists, so the unique constraint rejects the second one and the credit change must roll back.
        ledger.save(new SagaLedgerEntry(id, SagaLedgerEntry.Type.REFUND, 100, Instant.now()));
        service.cancel(id);
        for (int attempt = 1; attempt <= SagaOrder.MAX_ATTEMPTS; attempt++) {
            clock.advance(Duration.ofSeconds(10));
            worker.tick();
            assertThat(service.get(id).attempts()).isEqualTo(attempt);
            assertThat(service.get(id).lastError()).isEqualTo("Step REFUND failed");
            assertState(9, 900);
            assertThat(reservations.existsById(id)).isTrue();
            if (attempt < SagaOrder.MAX_ATTEMPTS) {
                assertThat(service.get(id).status()).isEqualTo("CANCELLING");
                worker.tick();
                assertThat(service.get(id).attempts()).as("not due before the backoff ends").isEqualTo(attempt);
            }
        }
        assertThat(service.get(id).status()).isEqualTo("MANUAL_REVIEW");
        clock.advance(Duration.ofMinutes(5));
        worker.tick();
        assertThat(service.get(id).attempts()).isEqualTo(SagaOrder.MAX_ATTEMPTS);
    }

    @Test
    void transientFailureRecoversWithoutRepeatingEffects() {
        UUID id = create(1);
        finish(id, "COMPLETED");
        credit.deleteAllInBatch();
        service.cancel(id);
        worker.tick();
        assertThat(service.get(id).attempts()).isEqualTo(1);
        credit.save(new SagaCredit(900));
        clock.advance(Duration.ofSeconds(10));
        finish(id, "CANCELLED");
        assertState(10, 1000);
        assertLedger(id, 1, 1);
    }

    private UUID create(int quantity) {
        return service.create(new CreateOrder(UUID.randomUUID(), sku, quantity)).id();
    }

    private void finish(UUID id, String status) {
        for (int i = 0; i < 12 && !service.get(id).status().equals(status); i++) {
            clock.advance(Duration.ofSeconds(5));
            worker.tick();
        }
        assertThat(service.get(id).status()).isEqualTo(status);
    }

    private void runWorkers(UUID id, String status) throws Exception {
        for (int i = 0; i < 12 && !service.get(id).status().equals(status); i++) tickConcurrently();
        assertThat(service.get(id).status()).isEqualTo(status);
    }

    private void tickConcurrently() throws Exception {
        // A step that lost a race and was rolled back becomes due again.
        clock.advance(Duration.ofSeconds(5));
        List<Callable<Void>> ticks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            SagaWorker other = newWorker();
            ticks.add(() -> { other.tick(); return null; });
        }
        Concurrently.run(ticks);
    }

    private boolean hasActiveOrders() {
        return orders.findAll().stream().anyMatch(order ->
                order.status() == SagaOrder.Status.PROCESSING || order.status() == SagaOrder.Status.CANCELLING);
    }

    private void assertState(int available, long balance) {
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(available);
        assertThat(credit.findById(SagaCredit.ACCOUNT).orElseThrow().balanceCents()).isEqualTo(balance);
    }

    private void assertLedger(UUID id, int charges, int refunds) {
        assertThat(ledger.existsByOrderIdAndEntryType(id, SagaLedgerEntry.Type.CHARGE)).isEqualTo(charges == 1);
        assertThat(ledger.existsByOrderIdAndEntryType(id, SagaLedgerEntry.Type.REFUND)).isEqualTo(refunds == 1);
        assertThat(ledger.count()).isGreaterThanOrEqualTo(charges + refunds);
    }
}
