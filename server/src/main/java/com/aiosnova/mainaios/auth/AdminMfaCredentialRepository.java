package com.aiosnova.mainaios.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
public class AdminMfaCredentialRepository {

    private final JdbcTemplate jdbc;

    public AdminMfaCredentialRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean hasConfirmedCredential(long adminUserId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM admin_mfa_credentials
                    WHERE admin_user_id = ?
                      AND confirmed_at IS NOT NULL
                )
                """, Boolean.class, adminUserId));
    }

    public Optional<MfaCredential> findByAdminUserIdForUpdate(long adminUserId) {
        return jdbc.query("""
                SELECT totp_secret_encrypted, confirmed_at, last_accepted_time_step
                FROM admin_mfa_credentials
                WHERE admin_user_id = ?
                FOR UPDATE
                """,
                (rs, rowNum) -> {
                    Timestamp confirmedAt = rs.getTimestamp("confirmed_at");
                    return new MfaCredential(
                            rs.getBytes("totp_secret_encrypted"),
                            confirmedAt == null ? null : confirmedAt.toInstant(),
                            rs.getObject("last_accepted_time_step", Long.class)
                    );
                },
                adminUserId
        ).stream().findFirst();
    }

    public void insertPending(long adminUserId, byte[] encryptedSecret) {
        int inserted = jdbc.update("""
                INSERT INTO admin_mfa_credentials (
                    admin_user_id,
                    totp_secret_encrypted,
                    confirmed_at
                )
                VALUES (?, ?, NULL)
                """,
                adminUserId,
                encryptedSecret
        );

        if (inserted != 1) {
            throw new IllegalStateException("Expected to insert exactly one pending MFA credential");
        }
    }

    public boolean confirmPending(long adminUserId, long acceptedTimeStep) {
        return jdbc.update("""
                UPDATE admin_mfa_credentials
                SET confirmed_at = CURRENT_TIMESTAMP,
                    last_accepted_time_step = ?
                WHERE admin_user_id = ?
                  AND confirmed_at IS NULL
                """,
                acceptedTimeStep,
                adminUserId
        ) == 1;
    }

    public boolean advanceAcceptedTimeStep(long adminUserId, long acceptedTimeStep) {
        return jdbc.update("""
                UPDATE admin_mfa_credentials
                SET last_accepted_time_step = ?
                WHERE admin_user_id = ?
                  AND confirmed_at IS NOT NULL
                  AND (last_accepted_time_step IS NULL OR last_accepted_time_step < ?)
                """,
                acceptedTimeStep,
                adminUserId,
                acceptedTimeStep
        ) == 1;
    }

    public record MfaCredential(
            byte[] encryptedSecret,
            Instant confirmedAt,
            Long lastAcceptedTimeStep
    ) {}
}