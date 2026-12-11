package com.aiosnova.mainaios.auth;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Profile("database")
@Repository
public class AdminUserRepository {
    private final JdbcTemplate jdbc;

    public AdminUserRepository(JdbcTemplate jdbc){
        this.jdbc = jdbc;
    }

    public Optional<AdminUser> findActiveByEmail(String email){
        return jdbc.query("""
                SELECT id, email
                FROM admin_users
                WHERE email = ? AND is_active = TRUE
                """,
                (rs, rowNum) -> new AdminUser(
                    rs.getLong("id"),
                    rs.getString("email")
                ),
                email
            ).stream().findFirst();
    }

    public boolean lockActiveById(long adminUserId) {
    return !jdbc.queryForList("""
            SELECT id
            FROM admin_users
            WHERE id = ? AND is_active = TRUE
            FOR UPDATE
            """, Long.class, adminUserId).isEmpty();
    }

    public record AdminUser(long id, String email) {
    }
}
