package com.aiosnova.mainaios.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
public class AdminSessionRepository {

    private final JdbcTemplate jdbc;

    public AdminSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertPendingMfa(
            long adminUserId,
            String tokenHash,
            Instant otpVerifiedAt,
            Instant expiresAt
    ) {
        int inserted = jdbc.update("""
                INSERT INTO admin_sessions (
                    admin_user_id,
                    token_hash,
                    otp_verified_at,
                    mfa_verified_at,
                    expires_at
                )
                VALUES (?, ?, ?, NULL, ?)
                """,
                adminUserId,
                tokenHash,
                Timestamp.from(otpVerifiedAt),
                Timestamp.from(expiresAt)
        );

        if (inserted != 1) {
            throw new IllegalStateException("Expected to insert exactly one pending MFA session");
        }
    }

    public void insertAuthenticated(
            long adminUserId,
            String tokenHash,
            Instant otpVerifiedAt,
            Instant mfaVerifiedAt,
            Instant expiresAt
    ) {
        int inserted = jdbc.update("""
                INSERT INTO admin_sessions (
                    admin_user_id,
                    token_hash,
                    otp_verified_at,
                    mfa_verified_at,
                    expires_at
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                adminUserId,
                tokenHash,
                Timestamp.from(otpVerifiedAt),
                Timestamp.from(mfaVerifiedAt),
                Timestamp.from(expiresAt)
        );

        if (inserted != 1) {
            throw new IllegalStateException("Expected to insert exactly one authenticated session");
        }
    }

    public Optional<PendingMfaSession> findPendingMfaByTokenHash(String tokenHash) {
        return jdbc.query("""
                SELECT s.id AS session_id, s.admin_user_id, u.email, s.otp_verified_at
                FROM admin_sessions s
                JOIN admin_users u ON u.id = s.admin_user_id
                WHERE s.token_hash = ?
                  AND s.expires_at > CURRENT_TIMESTAMP
                  AND s.revoked_at IS NULL
                  AND s.mfa_verified_at IS NULL
                  AND u.is_active = TRUE
                """,
                (rs, rowNum) -> new PendingMfaSession(
                        rs.getLong("session_id"),
                        rs.getLong("admin_user_id"),
                        rs.getString("email"),
                        rs.getTimestamp("otp_verified_at").toInstant()
                ),
                tokenHash
        ).stream().findFirst();
    }

    public boolean lockPendingMfaSession(long sessionId, String tokenHash) {
        return !jdbc.queryForList("""
                SELECT id
                FROM admin_sessions
                WHERE id = ?
                  AND token_hash = ?
                  AND expires_at > CURRENT_TIMESTAMP
                  AND revoked_at IS NULL
                  AND mfa_verified_at IS NULL
                FOR UPDATE
                """, Long.class, sessionId, tokenHash).isEmpty();
    }

    public boolean revokePendingMfaSession(long sessionId) {
        return jdbc.update("""
                UPDATE admin_sessions
                SET revoked_at = CURRENT_TIMESTAMP
                WHERE id = ?
                  AND expires_at > CURRENT_TIMESTAMP
                  AND revoked_at IS NULL
                  AND mfa_verified_at IS NULL
                """, sessionId) == 1;
    }

    public Optional<AuthenticatedAdminSession> findAuthenticatedByTokenHash(String tokenHash) {
        return jdbc.query("""
                SELECT s.id AS session_id, s.admin_user_id, u.email, s.expires_at
                FROM admin_sessions s
                JOIN admin_users u ON u.id = s.admin_user_id
                WHERE s.token_hash = ?
                  AND s.mfa_verified_at IS NOT NULL
                  AND s.expires_at > CURRENT_TIMESTAMP
                  AND s.revoked_at IS NULL
                  AND u.is_active = TRUE
                """,
                (rs, rowNum) -> new AuthenticatedAdminSession(
                        rs.getLong("session_id"),
                        rs.getLong("admin_user_id"),
                        rs.getString("email"),
                        rs.getTimestamp("expires_at").toInstant()
                ),
                tokenHash
        ).stream().findFirst();
    }

    public boolean revokeAuthenticatedSession(long sessionId) {
    return jdbc.update("""
            UPDATE admin_sessions
            SET revoked_at = CURRENT_TIMESTAMP
            WHERE id = ?
              AND mfa_verified_at IS NOT NULL
              AND expires_at > CURRENT_TIMESTAMP
              AND revoked_at IS NULL
            """, sessionId) == 1;
}

    public record PendingMfaSession(
            long sessionId,
            long adminUserId,
            String email,
            Instant otpVerifiedAt
    ) {}

    public record AuthenticatedAdminSession(
            long sessionId,
            long adminUserId,
            String email,
            Instant expiresAt
    ) {}
}