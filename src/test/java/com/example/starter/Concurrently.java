package com.example.starter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class Concurrently {
    private Concurrently() {}

    /** Releases every action at the same moment, one thread each, and returns results in order. */
    public static <T> List<T> run(List<? extends Callable<T>> actions) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(actions.size());
        try (ExecutorService pool = Executors.newFixedThreadPool(actions.size())) {
            List<Future<T>> futures = actions.stream().map(action -> pool.submit(() -> {
                barrier.await(15, TimeUnit.SECONDS);
                return action.call();
            })).toList();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) results.add(future.get(60, TimeUnit.SECONDS));
            return results;
        }
    }
}
