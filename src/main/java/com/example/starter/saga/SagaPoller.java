package com.example.starter.saga;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("${app.saga.enabled:false} && ${app.saga.poll-enabled:true}")
@RequiredArgsConstructor
class SagaPoller {
    private final SagaWorker worker;

    @Scheduled(fixedDelayString = "${app.saga.poll-delay-ms:1000}")
    void poll() {
        worker.tick();
    }
}

