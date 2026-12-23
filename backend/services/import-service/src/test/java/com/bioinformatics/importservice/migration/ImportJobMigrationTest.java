package com.bioinformatics.importservice.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The other tests generate their schema from the entities, so only this one runs the real migrations.
 */
class ImportJobMigrationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void upgrade_replacesTheStrategyWithSkippedCountsAndKeepsTheJobs() {
        migrate("1");
        jdbc.update("INSERT INTO import_batch.import_job (status, file_name) VALUES ('COMPLETED', 'old.dat')");

        migrate("latest");

        assertThat(jdbc.queryForMap("SELECT * FROM import_batch.import_job"))
                .containsEntry("file_name", "old.dat")
                .containsEntry("skipped_existing", 0)
                .containsEntry("skipped_invalid", 0)
                .doesNotContainKey("strategy");
    }

    private static void migrate(String target) {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .defaultSchema("import_batch")
                .createSchemas(true)
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }
}
