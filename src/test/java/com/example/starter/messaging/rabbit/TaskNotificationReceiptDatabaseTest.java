package com.example.starter.messaging.rabbit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"app.auth.enabled=false", "app.rabbit.enabled=false"})
@ActiveProfiles("test")
class TaskNotificationReceiptDatabaseTest {
    @Autowired TaskNotificationReceipt receipts;
    @Autowired NotificationReceiptRepository stored;

    @Test
    void acceptsIdenticalRedeliveryAndRejectsConflictingContents() {
        UUID id = UUID.randomUUID();
        try {
            receipts.record(new TaskNotification(id, 10L));
            receipts.record(new TaskNotification(id, 10L));
            assertThatThrownBy(() -> receipts.record(new TaskNotification(id, 11L)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("different contents");
            assertThat(storedTask(id)).isEqualTo(10L);
        } finally {
            cleanup(id);
        }
    }

    @Test
    void concurrentIdenticalDeliveriesBothSucceed() throws Exception {
        UUID id = UUID.randomUUID();
        try {
            assertThat(deliverConcurrently(id, 20L, 20L)).containsExactly(true, true);
            assertThat(storedTask(id)).isEqualTo(20L);
        } finally {
            cleanup(id);
        }
    }

    @Test
    void concurrentConflictingDeliveriesAcceptExactlyOne() throws Exception {
        UUID id = UUID.randomUUID();
        try {
            List<Boolean> results = deliverConcurrently(id, 30L, 31L);
            assertThat(results).containsExactlyInAnyOrder(true, false);
            assertThat(storedTask(id)).isIn(30L, 31L);
            assertThat(storedTask(id)).isEqualTo(results.get(0) ? 30L : 31L);
        } finally {
            cleanup(id);
        }
    }

    private List<Boolean> deliverConcurrently(UUID id, long firstTask, long secondTask) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch ready = new CountDownLatch(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> deliver(id, firstTask, ready, start));
            Future<Boolean> second = executor.submit(() -> deliver(id, secondTask, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(15, TimeUnit.SECONDS);
        }
    }

    private boolean deliver(UUID id, long taskId, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for delivery start");
        }
        try {
            receipts.record(new TaskNotification(id, taskId));
            return true;
        } catch (IllegalArgumentException conflict) {
            return false;
        }
    }

    private Long storedTask(UUID id) {
        return stored.findById(id).orElseThrow().event().taskId();
    }

    private void cleanup(UUID id) {
        stored.deleteById(id);
    }
}
