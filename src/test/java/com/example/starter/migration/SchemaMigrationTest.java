package com.example.starter.migration;

import jakarta.persistence.EntityManager;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.Scope;
import liquibase.changelog.FastCheckService;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Starting this context already proves that the migrated schema passes Hibernate validation. */
@SpringBootTest(properties = "app.auth.enabled=false")
@ActiveProfiles("test")
class SchemaMigrationTest {
    @Autowired DataSource dataSource;
    @Autowired EntityManager entities;
    @Autowired TransactionTemplate tx;

    @Test
    void everyChangesetRollsBackAndReapplies() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            Database database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            Liquibase liquibase = new Liquibase("db/changelog/master.yaml", new ClassLoaderResourceAccessor(), database);
            int applied = database.getRanChangeSetList().size();
            assertThat(applied).isPositive();
            assertThat(liquibase.listUnrunChangeSets(new Contexts(), new LabelExpression())).isEmpty();
            try {
                liquibase.rollback(applied, null, new Contexts(), new LabelExpression());
                assertThat(tableExists("tasks")).isFalse();
                assertThat(tableExists("saga_orders")).isFalse();
            } finally {
                // Other tests use the same database. Liquibase caches "up to date" results within a JVM.
                Scope.getCurrentScope().getSingleton(FastCheckService.class).clearCache();
                liquibase.update(new Contexts());
            }
            assertThat(tableExists("tasks")).isTrue();
            assertThat(liquibase.listUnrunChangeSets(new Contexts(), new LabelExpression())).isEmpty();
        }
    }

    @Test
    void databaseRejectsInvalidValues() {
        // Bulk statements bypass Java validation, so only the database constraint can reject these.
        tx.executeWithoutResult(status -> {
            entities.createQuery("insert into SagaInventory(sku, available) values ('check', 1)").executeUpdate();
            entities.createQuery("insert into OutboxEvent(eventId, taskId, title, status, attempts, nextAttemptAt, createdAt)"
                            + " values (:id, 1, 'check', SENT, 0, :now, :now)")
                    .setParameter("id", UUID.randomUUID()).setParameter("now", Instant.now()).executeUpdate();
        });
        try {
            assertRejected("saga_inventory_available_check",
                    "update SagaInventory i set i.available = -1 where i.sku = 'check'");
            assertRejected("task_snapshot_outbox_attempts",
                    "update OutboxEvent e set e.attempts = -1 where e.title = 'check'");
        } finally {
            tx.executeWithoutResult(status -> {
                entities.createQuery("delete from SagaInventory i where i.sku = 'check'").executeUpdate();
                entities.createQuery("delete from OutboxEvent e where e.title = 'check'").executeUpdate();
            });
        }
    }

    private void assertRejected(String constraint, String jpql) {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> entities.createQuery(jpql).executeUpdate()))
                .rootCause().message().containsIgnoringCase(constraint);
    }

    private boolean tableExists(String name) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            String stored = connection.getMetaData().storesUpperCaseIdentifiers() ? name.toUpperCase() : name;
            try (ResultSet tables = connection.getMetaData().getTables(
                    connection.getCatalog(), connection.getSchema(), stored, new String[]{"TABLE"})) {
                return tables.next();
            }
        }
    }
}
