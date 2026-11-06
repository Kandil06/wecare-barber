package com.wecare.barber.config;

import com.wecare.barber.domain.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Hibernate puts a check constraint on users.role listing the roles that existed when the table was made,
 * and ddl-auto=update never changes it. So a role added later (MODERATOR) would be refused by PostgreSQL.
 * At startup, before anything else saves users, this rewrites the constraint from the current {@link Role} values.
 * It does the same for notifications.type from the current NotificationType values.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RoleConstraintUpdater implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(RoleConstraintUpdater.class);

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;

    public RoleConstraintUpdater(DataSource dataSource, JdbcTemplate jdbc) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) throws Exception {
        try (Connection c = dataSource.getConnection()) {
            if (!c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres")) {
                return; // H2 tests recreate the table each run, so it's already right there
            }
        }
        String roles = Arrays.stream(Role.values()).map(r -> "'" + r.name() + "'").collect(Collectors.joining(", "));
        jdbc.execute("ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check");
        jdbc.execute("ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN (" + roles + "))");
        log.info("users.role may be: {}", roles);

        // Same problem for notifications.type: a type added later (NEW_BOOKING, BOOKING_CONFIRMED) would be refused,
        // and since a new booking notifies the barber in the same transaction, the booking itself would fail.
        String types = Arrays.stream(com.wecare.barber.domain.NotificationType.values())
                .map(t -> "'" + t.name() + "'").collect(Collectors.joining(", "));
        jdbc.execute("ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check");
        jdbc.execute("ALTER TABLE notifications ADD CONSTRAINT notifications_type_check CHECK (type IN (" + types + "))");
        log.info("notifications.type may be: {}", types);
    }
}
