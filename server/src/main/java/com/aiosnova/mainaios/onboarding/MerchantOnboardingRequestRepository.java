package com.aiosnova.mainaios.onboarding;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
public class MerchantOnboardingRequestRepository {

    private final JdbcTemplate jdbc;

    public MerchantOnboardingRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertPending(
            String requestId,
            long adminUserId,
            String payloadJson
    ) {
        int inserted = jdbc.update("""
                INSERT INTO merchant_onboarding_requests (
                    request_id,
                    created_by,
                    payload,
                    status
                )
                VALUES (?, ?, ?, 'PENDING')
                """,
                requestId,
                adminUserId,
                payloadJson
        );

        if (inserted != 1) {
            throw new IllegalStateException(
                    "Expected to insert exactly one merchant onboarding request"
            );
        }
    }

    public List<OnboardingRequestSummary> findAll() {
        return jdbc.query("""
                SELECT
                    request_id,
                    merchant_name,
                    owner_name,
                    owner_email,
                    owner_phone,
                    status,
                    aiosnova_merchant_id,
                    failure_reason
                FROM merchant_onboarding_requests
                WHERE deleted_at IS NULL
                ORDER BY created_at DESC, id DESC
                """,
                MerchantOnboardingRequestRepository::mapSummary
        );
    }

    public Optional<StoredOnboardingRequest> findByRequestId(
            String requestId
    ) {
        return jdbc.query("""
                SELECT
                    request_id,
                    payload,
                    status,
                    aiosnova_merchant_id,
                    failure_reason
                FROM merchant_onboarding_requests
                WHERE request_id = ?
                  AND deleted_at IS NULL
                """,
                MerchantOnboardingRequestRepository::mapRequest,
                requestId
        ).stream().findFirst();
    }

    public Optional<String> findRequestIdByMerchantId(String aiosnovaMerchantId) {
        return jdbc.queryForList("""
                SELECT request_id
                FROM merchant_onboarding_requests
                WHERE aiosnova_merchant_id = ?
                  AND deleted_at IS NULL
                """, String.class, aiosnovaMerchantId).stream().findFirst();
    }

    public boolean markCompleted(
            String requestId,
            String aiosnovaMerchantId
    ) {
        return jdbc.update("""
                UPDATE merchant_onboarding_requests
                SET status = 'COMPLETED',
                    aiosnova_merchant_id = ?,
                    failure_reason = NULL
                WHERE request_id = ?
                  AND status = 'PENDING'
                  AND aiosnova_merchant_id IS NULL
                  AND deleted_at IS NULL
                """,
                aiosnovaMerchantId,
                requestId
        ) == 1;
    }

    public void setFailureReason(
            String requestId,
            String failureReason
    ) {
        jdbc.update("""
                UPDATE merchant_onboarding_requests
                SET failure_reason = ?
                WHERE request_id = ?
                  AND status = 'PENDING'
                """,
                failureReason,
                requestId
        );
    }

    /** Replaces the payload only while AIOSNova is known to have turned it down for this reason. */
    public boolean replaceRejectedPayload(
            String requestId,
            String failureReason,
            String payloadJson
    ) {
        return jdbc.update("""
                UPDATE merchant_onboarding_requests
                SET payload = ?,
                    failure_reason = NULL,
                    version = version + 1
                WHERE request_id = ?
                  AND status = 'PENDING'
                  AND aiosnova_merchant_id IS NULL
                  AND failure_reason = ?
                  AND deleted_at IS NULL
                """,
                payloadJson,
                requestId,
                failureReason
        ) == 1;
    }

    public Optional<OnboardingRequestRecord> findRecord(String requestId) {
        return jdbc.query("""
                SELECT r.request_id, r.payload, r.status, r.aiosnova_merchant_id, r.failure_reason,
                       r.version, r.created_at, u.email AS created_by_email
                FROM merchant_onboarding_requests r
                JOIN admin_users u ON u.id = r.created_by
                WHERE r.request_id = ?
                  AND r.deleted_at IS NULL
                """,
                (rs, rowNum) -> new OnboardingRequestRecord(
                        rs.getString("request_id"),
                        rs.getString("payload"),
                        rs.getString("status"),
                        rs.getString("aiosnova_merchant_id"),
                        rs.getString("failure_reason"),
                        rs.getInt("version"),
                        rs.getString("created_by_email"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                requestId
        ).stream().findFirst();
    }

    public boolean replacePayload(String requestId, String status, int version, String payloadJson) {
        return jdbc.update("""
                UPDATE merchant_onboarding_requests
                SET payload = ?,
                    failure_reason = NULL,
                    version = version + 1
                WHERE request_id = ?
                  AND status = ?
                  AND version = ?
                  AND deleted_at IS NULL
                """, payloadJson, requestId, status, version) == 1;
    }

    public boolean markDeleted(String requestId, int version) {
        return jdbc.update("""
                UPDATE merchant_onboarding_requests
                SET deleted_at = CURRENT_TIMESTAMP,
                    version = version + 1
                WHERE request_id = ?
                  AND version = ?
                  AND deleted_at IS NULL
                """, requestId, version) == 1;
    }

    private static OnboardingRequestSummary mapSummary(
            ResultSet rs,
            int rowNum
    ) throws SQLException {
        return new OnboardingRequestSummary(
                rs.getString("request_id"),
                rs.getString("merchant_name"),
                rs.getString("owner_name"),
                rs.getString("owner_email"),
                rs.getString("owner_phone"),
                rs.getString("status"),
                rs.getString("aiosnova_merchant_id"),
                rs.getString("failure_reason")
        );
    }

    private static StoredOnboardingRequest mapRequest(
            ResultSet rs,
            int rowNum
    ) throws SQLException {
        return new StoredOnboardingRequest(
                rs.getString("request_id"),
                rs.getString("payload"),
                rs.getString("status"),
                rs.getString("aiosnova_merchant_id"),
                rs.getString("failure_reason")
        );
    }

    public record OnboardingRequestSummary(
            String requestId,
            String merchantName,
            String ownerName,
            String ownerEmail,
            String ownerPhone,
            String status,
            String aiosnovaMerchantId,
            String failureReason
    ) {}

    public record OnboardingRequestRecord(
            String requestId,
            String payloadJson,
            String status,
            String aiosnovaMerchantId,
            String failureReason,
            int version,
            String createdBy,
            Instant createdAt
    ) {}

    public record StoredOnboardingRequest(
            String requestId,
            String payloadJson,
            String status,
            String aiosnovaMerchantId,
            String failureReason
    ) {}
}