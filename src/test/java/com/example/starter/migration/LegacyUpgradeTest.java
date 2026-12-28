package com.example.starter.migration;

import com.example.starter.Application;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.DirectoryResourceAccessor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClient;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Upgrades databases created by the original PostgreSQL SQL migrations, which are kept unchanged under
 * src/test/resources/legacy. This is the only test that uses SQL, because it reproduces that history.
 */
@Tag("postgresql")
class LegacyUpgradeTest {
    private static final String URL = System.getenv("TEST_DB_URL");
    private static final String USER = System.getenv("TEST_DB_USERNAME");
    private static final String PASSWORD = System.getenv("TEST_DB_PASSWORD");

    @ParameterizedTest(name = "from {0} original changesets")
    @CsvSource({"4, 12", "7, 0"})
    void existingDatabaseKeepsItsHistoryAndData(int legacyChangesets, int executedOnUpgrade) throws Exception {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        JdbcClient admin = JdbcClient.create(new DriverManagerDataSource(URL, USER, PASSWORD));
        admin.sql("CREATE SCHEMA " + schema).update();
        String url = URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
        DriverManagerDataSource source = new DriverManagerDataSource(url, USER, PASSWORD);
        JdbcClient db = JdbcClient.create(source);
        try {
            try (Connection connection = source.getConnection()) {
                Database database = DatabaseFactory.getInstance()
                        .findCorrectDatabaseImplementation(new JdbcConnection(connection));
                new Liquibase("db/changelog/master.yaml",
                        new DirectoryResourceAccessor(Path.of("src/test/resources/legacy")), database)
                        .update(legacyChangesets, new Contexts(), null);
            }
            db.sql("INSERT INTO tasks(title) VALUES ('Before upgrade')").update();
            List<Map<String, Object>> history = history(db);
            assertThat(history).hasSize(legacyChangesets);

            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(Application.class).run(
                    "--server.port=0", "--app.auth.enabled=false", "--app.saga.enabled=true",
                    "--spring.datasource.url=" + url, "--spring.datasource.username=" + USER,
                    "--spring.datasource.password=" + PASSWORD)) {
                // Original rows, including checksums, are untouched. Replacements of applied changesets do not run.
                assertThat(history(db)).startsWith(history.toArray(Map[]::new));
                assertThat(db.sql("SELECT count(*) FROM databasechangelog WHERE filename LIKE '%.yaml' AND exectype = 'EXECUTED'")
                        .query(Integer.class).single()).isEqualTo(executedOnUpgrade);
                RestClient api = RestClient.create(
                        "http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port"));
                assertThat(api.get().uri("/api/v1/tasks/1").retrieve().body(Map.class))
                        .containsEntry("title", "Before upgrade").containsEntry("version", 0);
                assertThat(api.put().uri("/api/v1/tasks/1").body(Map.of("title", "After upgrade")).retrieve().body(Map.class))
                        .containsEntry("version", 1);
                Map order = api.post().uri("/api/v1/orders")
                        .body(Map.of("requestId", UUID.randomUUID(), "sku", "none", "quantity", 1)).retrieve().body(Map.class);
                assertThat(order).containsEntry("status", "PROCESSING");
            }
        } finally {
            admin.sql("DROP SCHEMA " + schema + " CASCADE").update();
        }
    }

    private static List<Map<String, Object>> history(JdbcClient db) {
        return db.sql("SELECT * FROM databasechangelog ORDER BY orderexecuted").query().listOfRows();
    }
}
