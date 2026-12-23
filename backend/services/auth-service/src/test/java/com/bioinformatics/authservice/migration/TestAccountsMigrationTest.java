package com.bioinformatics.authservice.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test accounts have public passwords, so they must exist only where db/dev is explicitly enabled.
 */
class TestAccountsMigrationTest {

    private static final String MIGRATIONS = "classpath:db/migration";
    private static final String DEV_ACCOUNTS = "classpath:db/dev";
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

    @BeforeEach
    void dropSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS auth CASCADE");
    }

    @Test
    void freshDatabase_hasNoAccountsByDefault() {
        migrate(null, MIGRATIONS);

        assertThat(usernames()).isEmpty();
    }

    @Test
    void upgrade_removesSeededAccountsAndTheirTokens() {
        migrate("1", MIGRATIONS);
        assertThat(usernames()).containsExactly("admin_test", "user_test");
        jdbc.update("""
                INSERT INTO auth.refresh_token (user_id, token_hash, expires_at)
                SELECT id, username, now() + interval '1 day' FROM auth.app_user
                """);

        migrate(null, MIGRATIONS);

        assertThat(usernames()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth.refresh_token", Integer.class)).isZero();
    }

    @Test
    void upgrade_keepsOtherAccountsAndChangedPasswords() {
        migrate("1", MIGRATIONS);
        jdbc.update("UPDATE auth.app_user SET password = 'changed' WHERE username = 'admin_test'");
        jdbc.update("INSERT INTO auth.app_user (username, password) VALUES ('real_user', 'hash')");

        migrate(null, MIGRATIONS);

        assertThat(usernames()).containsExactly("admin_test", "real_user");
    }

    @Test
    void devLocation_createsAccountsWithoutResettingThem() {
        migrate(null, MIGRATIONS, DEV_ACCOUNTS);
        assertThat(usernames()).containsExactly("admin_test", "user_test");
        jdbc.update("UPDATE auth.app_user SET password = 'changed' WHERE username = 'user_test'");

        migrate(null, MIGRATIONS, DEV_ACCOUNTS);

        assertThat(jdbc.queryForObject(
                "SELECT password FROM auth.app_user WHERE username = 'user_test'", String.class)).isEqualTo("changed");
    }

    private static void migrate(String target, String... locations) {
        var configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .defaultSchema("auth")
                .createSchemas(true)
                .locations(locations)
                .failOnMissingLocations(true);
        if (target != null) {
            configuration.target(target);
        }
        configuration.load().migrate();
    }

    private static List<String> usernames() {
        return jdbc.queryForList("SELECT username FROM auth.app_user ORDER BY username", String.class);
    }
}
