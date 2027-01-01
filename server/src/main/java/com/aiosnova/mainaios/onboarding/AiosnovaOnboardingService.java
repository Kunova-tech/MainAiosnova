package com.aiosnova.mainaios.onboarding;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Company;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Group;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Owner;
import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestRepository.StoredOnboardingRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("database")
@ConditionalOnProperty(prefix = "app.aiosnova.onboarding", name = "enabled", havingValue = "true")
public class AiosnovaOnboardingService {

        /** AIOSNova already has an account with the Owner email. It created nothing, so the email can be changed. */
        public static final String OWNER_EMAIL_IN_USE = "OWNER_EMAIL_IN_USE";
        private static final String OWNER_IN_ANOTHER_MERCHANT = "OWNER_IN_ANOTHER_MERCHANT";

        private static final String COMPANY_IN_USE = "COMPANY_IN_USE";
        private static final String MERCHANT_NOT_FOUND = "MERCHANT_NOT_FOUND";
        private static final String ADMIN_HEADER = "X-Main-Admin-Id";

        private static final Logger log = LoggerFactory.getLogger(AiosnovaOnboardingService.class);

        private final MerchantOnboardingRequestRepository repository;
        private final RestClient client;
        private final String onboardingPath;

        public AiosnovaOnboardingService(
                        MerchantOnboardingRequestRepository repository,
                        @Value("${app.aiosnova.onboarding.base-url}") String baseUrl,
                        @Value("${app.aiosnova.onboarding.path}") String onboardingPath,
                        @Value("${app.aiosnova.onboarding.service-token}") String serviceToken) {
                this.repository = repository;
                this.onboardingPath = onboardingPath;

                HttpClient httpClient = HttpClient.newBuilder()
                                .connectTimeout(Duration.ofSeconds(5))
                                .build();

                JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
                requestFactory.setReadTimeout(Duration.ofSeconds(15));

                this.client = RestClient.builder()
                                .baseUrl(baseUrl)
                                .requestFactory(requestFactory)
                                .defaultHeaders(headers -> headers.setBearerAuth(serviceToken))
                                .build();

                log.info("AIOSNova onboarding target: baseUrl={}, path={}", baseUrl, onboardingPath);
        }

        public SubmissionResult submit(String requestId) {
                StoredOnboardingRequest stored = findRequest(requestId);

                if ("COMPLETED".equals(stored.status()) && stored.aiosnovaMerchantId() != null) {
                        return toResult(stored);
                }

                if (!"PENDING".equals(stored.status()) || stored.aiosnovaMerchantId() != null) {
                        throw new ResponseStatusException(
                                        HttpStatus.CONFLICT, "Onboarding request is not pending");
                }

                // The outcome is unknown until AIOSNova answers, so an earlier reason no longer holds.
                if (stored.failureReason() != null) {
                        repository.setFailureReason(stored.requestId(), null);
                }

                AiosNovaOnboardingResponse response;
                try {
                        response = client.post()
                                        .uri(onboardingPath)
                                        .header("Idempotency-Key", stored.requestId())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(stored.payloadJson().getBytes(StandardCharsets.UTF_8))
                                        .retrieve()
                                        .body(AiosNovaOnboardingResponse.class);
                } catch (ResourceAccessException exception) {
                        Throwable transport = exception.getCause();
                        Throwable root = exception.getMostSpecificCause();

                        log.warn(
                                        "AIOSNova onboarding I/O failure: requestId={}, transport={}, "
                                                        + "transportDetail={}, rootCause={}, rootDetail={}",
                                        stored.requestId(),
                                        transport == null ? "unknown" : transport.getClass().getSimpleName(),
                                        transport == null ? null : transport.getMessage(),
                                        root.getClass().getSimpleName(),
                                        root.getMessage());

                        // AIOSNova may have completed the request before the connection failed.
                        return toResult(findRequest(stored.requestId()));
                } catch (RestClientResponseException exception) {
                        int upstreamStatus = exception.getStatusCode().value();
                        log.warn("AIOSNova onboarding HTTP failure: requestId={}, upstreamStatus={}",
                                        stored.requestId(), upstreamStatus);
                        if (upstreamStatus == HttpStatus.CONFLICT.value()) {
                                if (isOwnerEmailInUse(exception)) {
                                        repository.setFailureReason(stored.requestId(), OWNER_EMAIL_IN_USE);
                                        return new SubmissionResult(
                                                        stored.requestId(), "PENDING", null, OWNER_EMAIL_IN_USE);
                                }
                                throw new ResponseStatusException(
                                                HttpStatus.CONFLICT, "AIOSNova reported an onboarding conflict");
                        }
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "AIOSNova rejected the onboarding request");
                } catch (RestClientException exception) {
                        log.warn("AIOSNova onboarding response could not be read: requestId={}, exceptionType={}",
                                        stored.requestId(), exception.getClass().getSimpleName());
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "Unable to read the AIOSNova onboarding response");
                }

                if (response == null || response.merchantId() == null || response.merchantId().isBlank()) {
                        log.warn("AIOSNova onboarding response is missing merchantId: requestId={}",
                                        stored.requestId());
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "AIOSNova response is missing merchantId");
                }

                String merchantId = response.merchantId();

                if (!repository.markCompleted(stored.requestId(), merchantId)) {
                        StoredOnboardingRequest current = findRequest(stored.requestId());
                        if (!"COMPLETED".equals(current.status())
                                        || !merchantId.equals(current.aiosnovaMerchantId())) {
                                throw new ResponseStatusException(
                                                HttpStatus.CONFLICT,
                                                "Stored onboarding result does not match AIOSNova");
                        }
                        return toResult(current);
                }

                return new SubmissionResult(stored.requestId(), "COMPLETED", merchantId, null);
        }

        private static boolean isOwnerEmailInUse(RestClientResponseException exception) {
                return OWNER_EMAIL_IN_USE.equals(errorCode(exception));
        }

        private static String errorCode(RestClientResponseException exception) {
                try {
                        AiosNovaOnboardingError error = exception.getResponseBodyAs(AiosNovaOnboardingError.class);
                        return error == null ? null : error.code();
                } catch (RuntimeException unreadable) {
                        return null;
                }
        }

        /** The Merchant AIOSNova created for a request, when Main may have missed the answer. */
        public Optional<String> findCreatedMerchant(String requestId) {
                RequestOutcome outcome;
                try {
                        outcome = client.get()
                                        .uri(onboardingPath + "?requestId={requestId}", requestId)
                                        .retrieve()
                                        .body(RequestOutcome.class);
                } catch (RestClientException exception) {
                        log.warn("AIOSNova request outcome could not be read: requestId={}, exceptionType={}",
                                        requestId, exception.getClass().getSimpleName());
                        throw unconfirmed();
                }
                if (outcome == null) {
                        throw unconfirmed();
                }
                return Optional.ofNullable(outcome.merchantId());
        }

        /** The groups and companies a Merchant has in AIOSNova now. */
        public Organization organization(String merchantId) {
                return exchange(merchantId,
                                () -> client.get().uri(onboardingPath + "/{merchantId}/organization", merchantId),
                                response -> response.body(Organization.class))
                                .filter(Organization::complete)
                                .orElseThrow(AiosnovaOnboardingService::missing);
        }

        /**
         * A null owner leaves the Owner as they are. AIOSNova adds the groups and companies it does not have yet
         * and never changes or removes one; its answer is everything the Merchant has afterwards.
         */
        public Organization updateMerchant(long adminUserId, String merchantId, MerchantUpdate update) {
                UpdatedMerchant updated = exchange(merchantId, () -> client.put()
                                .uri(onboardingPath + "/{merchantId}", merchantId)
                                .header(ADMIN_HEADER, Long.toString(adminUserId))
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(update), response -> response.body(UpdatedMerchant.class))
                                .orElseThrow(AiosnovaOnboardingService::missing);
                // An AIOSNova that cannot add groups yet ignores them and answers without any.
                if (updated.organization() == null || !updated.organization().complete()) {
                        throw unconfirmed();
                }
                return updated.organization();
        }

        public void disableMerchant(long adminUserId, String merchantId) {
                requireFound(change(merchantId, () -> client.post()
                                .uri(onboardingPath + "/{merchantId}/disable", merchantId)
                                .header(ADMIN_HEADER, Long.toString(adminUserId))));
        }

        public void enableMerchant(long adminUserId, String merchantId) {
                requireFound(change(merchantId, () -> client.post()
                                .uri(onboardingPath + "/{merchantId}/enable", merchantId)
                                .header(ADMIN_HEADER, Long.toString(adminUserId))));
        }

        /** Also succeeds when AIOSNova no longer has the Merchant, so Main can drop its request. */
        public void deleteMerchant(long adminUserId, String merchantId) {
                change(merchantId, () -> client.delete()
                                .uri(onboardingPath + "/{merchantId}", merchantId)
                                .header(ADMIN_HEADER, Long.toString(adminUserId)));
        }

        /** Every Merchant in AIOSNova with its groups and companies, whoever onboarded it. */
        public List<NovaMerchant> listMerchants() {
                try {
                        List<NovaMerchant> merchants = client.get()
                                        .uri(onboardingPath + "/all")
                                        .retrieve()
                                        .body(new ParameterizedTypeReference<>() {});
                        if (merchants != null) {
                                return merchants;
                        }
                } catch (RestClientException exception) {
                        log.warn("AIOSNova Merchants could not be read: exceptionType={}",
                                        exception.getClass().getSimpleName());
                }
                throw new ResponseStatusException(
                                HttpStatus.BAD_GATEWAY, "Could not read the merchants from AIOSNova. Try again.");
        }

        /** Asks AIOSNova for a one-time link into a Merchant. The link is a credential: never log it. */
        public MerchantEntry openMerchant(long adminUserId, String merchantId, String groupId, String companyId) {
                MerchantEntry entry;
                try {
                        entry = client.post()
                                        .uri(onboardingPath + "/{merchantId}/support-access", merchantId)
                                        .header(ADMIN_HEADER, Long.toString(adminUserId))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(new MerchantEntryTarget(groupId, companyId))
                                        .retrieve()
                                        .body(MerchantEntry.class);
                } catch (RestClientResponseException exception) {
                        int upstreamStatus = exception.getStatusCode().value();
                        log.warn("AIOSNova refused entry to a Merchant: merchantId={}, upstreamStatus={}",
                                        merchantId, upstreamStatus);
                        if (upstreamStatus == 409
                                        || (upstreamStatus == 404 && MERCHANT_NOT_FOUND.equals(errorCode(exception)))) {
                                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                "This merchant was disabled or changed. Reload the page.");
                        }
                        throw unconfirmed();
                } catch (RestClientException exception) {
                        log.warn("AIOSNova entry to a Merchant failed: merchantId={}, exceptionType={}",
                                        merchantId, exception.getClass().getSimpleName());
                        throw unconfirmed();
                }
                if (entry == null || entry.url() == null || entry.merchantName() == null) {
                        throw unconfirmed();
                }
                return entry;
        }

        /** Returns false when AIOSNova says the Merchant does not exist. AIOSNova accepts every change twice. */
        private boolean change(String merchantId, Supplier<RestClient.RequestHeadersSpec<?>> request) {
                return exchange(merchantId, request, RestClient.ResponseSpec::toBodilessEntity).isPresent();
        }

        /** Empty when AIOSNova says the Merchant does not exist. */
        private <T> Optional<T> exchange(String merchantId, Supplier<RestClient.RequestHeadersSpec<?>> request,
                        Function<RestClient.ResponseSpec, T> read) {
                T answer;
                try {
                        answer = read.apply(request.get().retrieve());
                } catch (RestClientResponseException exception) {
                        int upstreamStatus = exception.getStatusCode().value();
                        String code = errorCode(exception);
                        if (upstreamStatus == 404 && MERCHANT_NOT_FOUND.equals(code)) {
                                return Optional.empty();
                        }
                        log.warn("AIOSNova refused a Merchant change: merchantId={}, upstreamStatus={}, code={}",
                                        merchantId, upstreamStatus, code);
                        if (upstreamStatus == 409) {
                                throw new ResponseStatusException(HttpStatus.CONFLICT, switch (code == null ? "" : code) {
                                        case OWNER_EMAIL_IN_USE ->
                                                "This Owner email already has an AIOSNova account. Enter another one.";
                                        case OWNER_IN_ANOTHER_MERCHANT ->
                                                "The Owner also belongs to another merchant, so this one can only stay disabled.";
                                        case COMPANY_IN_USE ->
                                                "This merchant already has a company with that code or name. Use another one.";
                                        default -> "The merchant's status in AIOSNova does not allow this. Reload the page.";
                                });
                        }
                        throw unconfirmed();
                } catch (RestClientException exception) {
                        log.warn("AIOSNova Merchant change could not be confirmed: merchantId={}, exceptionType={}",
                                        merchantId, exception.getClass().getSimpleName());
                        throw unconfirmed();
                }
                if (answer == null) {
                        throw unconfirmed();
                }
                return Optional.of(answer);
        }

        private static void requireFound(boolean found) {
                if (!found) {
                        throw missing();
                }
        }

        private static ResponseStatusException missing() {
                return new ResponseStatusException(HttpStatus.CONFLICT,
                                "This merchant no longer exists in AIOSNova. You can only delete it here.");
        }

        private static ResponseStatusException unconfirmed() {
                return new ResponseStatusException(
                                HttpStatus.BAD_GATEWAY, "AIOSNova did not confirm this. Try again.");
        }

        private StoredOnboardingRequest findRequest(String requestId) {
                return repository.findByRequestId(requestId)
                                .orElseThrow(() -> new ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "Onboarding request not found"));
        }

        private static SubmissionResult toResult(StoredOnboardingRequest request) {
                return new SubmissionResult(
                                request.requestId(), request.status(), request.aiosnovaMerchantId(),
                                request.failureReason());
        }

        public OwnerInvitationStatus getOwnerInvitationStatus(String requestId) {
                String merchantId = requireCompletedMerchantId(requestId);

                OwnerInvitationStatus result;
                try {
                        result = client.get()
                                        .uri(onboardingPath + "/{merchantId}/owner-invitation", merchantId)
                                        .retrieve()
                                        .body(OwnerInvitationStatus.class);
                } catch (RestClientResponseException exception) {
                        if (exception.getStatusCode().value() == 404) {
                                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Owner invitation not found");
                        }
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "AIOSNova rejected the invitation status request");
                } catch (RestClientException exception) {
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "Unable to read the AIOSNova invitation status");
                }

                if (result == null || !merchantId.equals(result.merchantId())) {
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "AIOSNova returned an invalid invitation status");
                }

                return result;
        }

        public OwnerInvitationResendResult resendOwnerInvitation(String requestId) {
                String merchantId = requireCompletedMerchantId(requestId);

                OwnerInvitationResendResult result;
                try {
                        result = client.post()
                                        .uri(onboardingPath + "/{merchantId}/owner-invitation/resend", merchantId)
                                        .retrieve()
                                        .body(OwnerInvitationResendResult.class);
                } catch (RestClientResponseException exception) {
                        if (exception.getStatusCode().value() == 404) {
                                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Owner invitation not found");
                        }
                        if (exception.getStatusCode().value() == 409) {
                                throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                "Owner invitation cannot be resent");
                        }
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "AIOSNova rejected the invitation resend request");
                } catch (RestClientException exception) {
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY, "Unable to confirm the AIOSNova invitation resend");
                }

                if (result == null
                                || !merchantId.equals(result.merchantId())
                                || result.invitationId() == null
                                || result.invitationId().isBlank()
                                || !("pending".equals(result.invitationStatus())
                                                || "sent".equals(result.invitationStatus()))) {
                        throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY,
                                        "AIOSNova returned an invalid invitation resend result");
                }

                return result;
        }

        private String requireCompletedMerchantId(String requestId) {
                StoredOnboardingRequest stored = findRequest(requestId);
                String merchantId = stored.aiosnovaMerchantId();

                if (!"COMPLETED".equals(stored.status()) || merchantId == null || merchantId.isBlank()) {
                        throw new ResponseStatusException(
                                        HttpStatus.CONFLICT, "Onboarding request is not completed");
                }

                return merchantId;
        }

        public record OwnerInvitationResendResult(
                        String merchantId,
                        String invitationId,
                        String invitationStatus) {
        }

        public record OwnerInvitationStatus(
                        String merchantId,
                        String invitationStatus,
                        Instant expiresAt,
                        boolean invitationExpired,
                        boolean ownerActivated,
                        boolean canResend,
                        String merchantStatus) {
        }

        public record AiosNovaOnboardingResponse(String merchantId) {
        }

        public record RequestOutcome(String merchantId) {
        }

        public record MerchantUpdate(
                        String merchantName, Owner owner, List<Group> groups, List<Company> independentCompanies) {
        }

        public record Organization(List<Group> groups, List<Company> independentCompanies) {
                private boolean complete() {
                        return groups != null && independentCompanies != null;
                }
        }

        public record UpdatedMerchant(Organization organization) {
        }

        public record NovaCompany(String id, String code, String name) {
        }

        public record NovaGroup(String id, String name, List<NovaCompany> companies) {
        }

        public record NovaMerchant(
                        String id,
                        String name,
                        String status,
                        String ownerName,
                        String ownerEmail,
                        List<NovaGroup> groups,
                        List<NovaCompany> independentCompanies) {
        }

        public record MerchantEntryTarget(String groupId, String companyId) {
        }

        public record MerchantEntry(String url, String merchantName, String targetName) {
        }

        public record AiosNovaOnboardingError(String code) {
        }

        public record SubmissionResult(
                        String requestId, String status, String aiosnovaMerchantId, String failureReason) {
        }
}