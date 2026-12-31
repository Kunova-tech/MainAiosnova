package com.aiosnova.mainaios.onboarding;

import java.sql.ResultSet;
import java.sql.SQLException;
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
                """,
                MerchantOnboardingRequestRepository::mapRequest,
                requestId
        ).stream().findFirst();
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
                    failure_reason = NULL
                WHERE request_id = ?
                  AND status = 'PENDING'
                  AND aiosnova_merchant_id IS NULL
                  AND failure_reason = ?
                """,
                payloadJson,
                requestId,
                failureReason
        ) == 1;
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

    public record StoredOnboardingRequest(
            String requestId,
            String payloadJson,
            String status,
            String aiosnovaMerchantId,
            String failureReason
    ) {}
}