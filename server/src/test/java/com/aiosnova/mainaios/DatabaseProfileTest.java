package com.aiosnova.mainaios;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class DatabaseProfileTest {
    @Test
    void databaseProfileCreatesConfiguredPoolWithoutOpeningConnections() {
        // An unreachable test address ensures startup/configuration needs no live DB.
        // Real connectivity is checked by Actuator after EC2 configuration.
        try (var context = new SpringApplicationBuilder(MainAiosnovaApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.profiles.active=database",
                    "--spring.flyway.enabled=false",
                     "--DB_URL=jdbc:mysql://127.0.0.1:1/mainaios",
                     "--DB_USERNAME=mainaios_test",
                     "--DB_PASSWORD=non-secret-test")) {
            var pool = assertInstanceOf(HikariDataSource.class, context.getBean(DataSource.class));
            assertEquals("jdbc:mysql://127.0.0.1:1/mainaios", pool.getJdbcUrl());
            assertEquals("mainaios_test", pool.getUsername());
            assertEquals(5, pool.getMaximumPoolSize());
            assertEquals("never", context.getEnvironment().getProperty("spring.sql.init.mode"));
        }
    }
}
