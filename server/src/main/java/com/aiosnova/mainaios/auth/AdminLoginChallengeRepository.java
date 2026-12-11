package com.aiosnova.mainaios.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("database")
public class AdminLoginChallengeRepository {
    private final JdbcTemplate jdbc;

    public AdminLoginChallengeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public int replace(
            String challengeRef,
            long adminUserId,
            String otpHash,
            Instant expiresAt
    ) {
        var activeAdminIds = jdbc.queryForList("""
                SELECT id
                FROM admin_users
                WHERE id = ? AND is_active = TRUE
                FOR UPDATE
                """, Long.class, adminUserId);

        if (activeAdminIds.isEmpty()) {
            return 0;
        }

        jdbc.update("""
                UPDATE admin_login_challenges
                SET consumed_at = CURRENT_TIMESTAMP
                WHERE admin_user_id = ? AND consumed_at IS NULL
                """, adminUserId);

        int inserted = jdbc.update("""
                INSERT INTO admin_login_challenges
                    (challenge_ref, admin_user_id, otp_hash, expires_at)
                VALUES (?, ?, ?, ?)
                """,
                challengeRef,
                adminUserId,
                otpHash,
                Timestamp.from(expiresAt)
        );

        if (inserted != 1) {
            throw new IllegalStateException("Expected to insert exactly one Email OTP challenge");
        }

        return inserted;
    }

    public Optional<Challenge> findByRef(String challengeRef) {
        return jdbc.query("""
                SELECT challenge_ref, admin_user_id, otp_hash,
                       expires_at, consumed_at, failed_attempts
                FROM admin_login_challenges
                WHERE challenge_ref = ?
                """,
                (rs, rowNum) -> new Challenge(
                        rs.getString("challenge_ref"),
                        rs.getLong("admin_user_id"),
                        rs.getString("otp_hash"),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("consumed_at") != null,
                        rs.getInt("failed_attempts")
                ),
                challengeRef
        ).stream().findFirst();
    }

    public int recordFailureIfUsable(String challengeRef, int maxFailedAttempts) {
        return jdbc.update("""
                UPDATE admin_login_challenges
                SET failed_attempts = failed_attempts + 1
                WHERE challenge_ref = ?
                  AND consumed_at IS NULL
                  AND expires_at > CURRENT_TIMESTAMP
                  AND failed_attempts < ?
                """, challengeRef, maxFailedAttempts);
    }

    public int consumeIfUsable(String challengeRef, int maxFailedAttempts) {
        return jdbc.update("""
                UPDATE admin_login_challenges
                SET consumed_at = CURRENT_TIMESTAMP
                WHERE challenge_ref = ?
                  AND consumed_at IS NULL
                  AND expires_at > CURRENT_TIMESTAMP
                  AND failed_attempts < ?
                """, challengeRef, maxFailedAttempts);
    }

    public record Challenge(
            String challengeRef,
            long adminUserId,
            String otpHash,
            Instant expiresAt,
            boolean consumed,
            int failedAttempts
    ) {}
}
