package com.aiosnova.mainaios.audit;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
@Profile("database")
public class AdminAuditRepository {

    private static final TypeReference<Map<String, Change>> CHANGES = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public AdminAuditRepository(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(long adminUserId, String action, String requestId, Map<String, Change> changes) {
        jdbc.update("""
                INSERT INTO admin_audit_logs (admin_user_id, action, request_id, changes)
                VALUES (?, ?, ?, ?)
                """,
                adminUserId,
                action,
                requestId,
                changes.isEmpty() ? null : json.writeValueAsString(changes)
        );
    }

    /** Newest first. */
    public List<Entry> findByRequestId(String requestId) {
        return jdbc.query("""
                SELECT a.id, a.action, u.email, a.changes, a.created_at
                FROM admin_audit_logs a
                JOIN admin_users u ON u.id = a.admin_user_id
                WHERE a.request_id = ?
                ORDER BY a.id DESC
                """,
                (rs, rowNum) -> {
                    String changes = rs.getString("changes");
                    return new Entry(
                            rs.getLong("id"),
                            rs.getString("action"),
                            rs.getString("email"),
                            changes == null ? Map.of() : json.readValue(changes, CHANGES),
                            rs.getTimestamp("created_at").toInstant()
                    );
                },
                requestId
        );
    }

    public record Change(String from, String to) {}

    public record Entry(long id, String action, String adminEmail, Map<String, Change> changes, Instant at) {}
}
