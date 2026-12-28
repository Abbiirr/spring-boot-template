package com.example.starter;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/** Counts SQL statements, to catch N+1 queries and needless round trips. Requires Hibernate statistics. */
public final class StatementCounter {
    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }

    private StatementCounter() {}

    public static long count(EntityManagerFactory factory, Action action) throws Exception {
        Statistics statistics = factory.unwrap(SessionFactory.class).getStatistics();
        if (!statistics.isStatisticsEnabled()) throw new IllegalStateException("Enable hibernate.generate_statistics");
        long before = statistics.getPrepareStatementCount();
        action.run();
        return statistics.getPrepareStatementCount() - before;
    }
}
