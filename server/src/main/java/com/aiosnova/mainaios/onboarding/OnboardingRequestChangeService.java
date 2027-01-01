package com.aiosnova.mainaios.onboarding;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import com.aiosnova.mainaios.audit.AdminAuditRepository;
import com.aiosnova.mainaios.audit.AdminAuditRepository.Change;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.MerchantUpdate;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.Organization;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.SubmissionResult;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Company;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Group;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Owner;
import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestRepository.OnboardingRequestRecord;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads, edits, disables and deletes onboarding requests. A COMPLETED request has a Merchant in AIOSNova,
 * which decides whether a change is allowed and makes it first; Main then records the same change.
 */
@Service
@Profile("database")
public class OnboardingRequestChangeService {

    private final MerchantOnboardingRequestRepository repository;
    private final MerchantOnboardingRequestService requests;
    private final AdminAuditRepository audit;
    private final TransactionOperations transactions;
    private final JsonMapper json;
    private final Optional<AiosnovaOnboardingService> aiosnova;

    public OnboardingRequestChangeService(
            MerchantOnboardingRequestRepository repository,
            MerchantOnboardingRequestService requests,
            AdminAuditRepository audit,
            TransactionOperations transactions,
            JsonMapper json,
            Optional<AiosnovaOnboardingService> aiosnova
    ) {
        this.repository = repository;
        this.requests = requests;
        this.audit = audit;
        this.transactions = transactions;
        this.json = json;
        this.aiosnova = aiosnova;
    }

    public OnboardingRequestDetail get(String requestId) {
        OnboardingRequestRecord request = find(requestId);
        return new OnboardingRequestDetail(
                request.requestId(), payloadOf(request), request.status(), request.aiosnovaMerchantId(),
                request.failureReason(), request.version(), request.createdBy(), request.createdAt(),
                audit.findByRequestId(requestId));
    }

    /** What the Merchant has in AIOSNova now, which Main's own record may have missed. */
    public Organization organization(String requestId) {
        return requireAiosnova().organization(requireCompleted(requestId).aiosnovaMerchantId());
    }

    public SubmissionResult update(long adminUserId, String requestId, UpdateRequest update) {
        OnboardingRequestRecord request = find(requestId);
        if (update == null || update.version() != request.version()) {
            throw stale();
        }
        CreateMerchantPayload current = payloadOf(request);
        boolean completed = isCompleted(request);

        CreateMerchantPayload submitted = new CreateMerchantPayload(
                update.merchantName(),
                update.owner() == null ? current.owner() : update.owner(),
                update.groups() == null ? current.groups() : update.groups(),
                update.independentCompanies() == null
                        ? current.independentCompanies() : update.independentCompanies());
        requests.validate(submitted);

        CreateMerchantPayload changed;
        if (completed) {
            // AIOSNova only adds groups and companies to a Merchant, so record what it has, not what was sent.
            Organization organization = requireAiosnova().updateMerchant(
                    adminUserId, request.aiosnovaMerchantId(), new MerchantUpdate(
                            submitted.merchantName(), update.owner(), update.groups(), update.independentCompanies()));
            changed = new CreateMerchantPayload(submitted.merchantName(), submitted.owner(),
                    organization.groups(), organization.independentCompanies());
        } else {
            requireNotCreated(request);
            changed = submitted;
        }

        transactions.executeWithoutResult(status -> {
            if (!repository.replacePayload(
                    requestId, request.status(), request.version(), json.writeValueAsString(changed))) {
                throw stale();
            }
            audit.record(adminUserId, "REQUEST_EDITED", requestId, changes(current, changed));
        });

        return completed
                ? new SubmissionResult(requestId, request.status(), request.aiosnovaMerchantId(), null)
                : requests.submitSaved(requestId);
    }

    public SubmissionResult changeOwnerEmail(long adminUserId, String requestId, String ownerEmail) {
        String before = payloadOf(find(requestId)).owner().email();
        SubmissionResult result = requests.changeOwnerEmail(requestId, ownerEmail);
        audit.record(adminUserId, "REQUEST_EDITED", requestId,
                Map.of("ownerEmail", new Change(before, ownerEmail.strip())));
        return result;
    }

    public void disable(long adminUserId, String requestId) {
        OnboardingRequestRecord request = requireCompleted(requestId);
        requireAiosnova().disableMerchant(adminUserId, request.aiosnovaMerchantId());
        audit.record(adminUserId, "MERCHANT_DISABLED", requestId, Map.of());
    }

    public void enable(long adminUserId, String requestId) {
        OnboardingRequestRecord request = requireCompleted(requestId);
        requireAiosnova().enableMerchant(adminUserId, request.aiosnovaMerchantId());
        audit.record(adminUserId, "MERCHANT_ENABLED", requestId, Map.of());
    }

    public void delete(long adminUserId, String requestId) {
        OnboardingRequestRecord request = find(requestId);
        if (isCompleted(request)) {
            requireAiosnova().deleteMerchant(adminUserId, request.aiosnovaMerchantId());
        } else {
            requireNotCreated(request);
        }

        transactions.executeWithoutResult(status -> {
            if (!repository.markDeleted(requestId, request.version())) {
                throw stale();
            }
            audit.record(adminUserId, "REQUEST_DELETED", requestId, Map.of());
        });
    }

    /** A PENDING request may already have a Merchant when AIOSNova's answer was lost. */
    private void requireNotCreated(OnboardingRequestRecord request) {
        if (aiosnova.isEmpty()) {
            return;
        }
        Optional<String> merchantId = aiosnova.get().findCreatedMerchant(request.requestId());
        if (merchantId.isPresent()) {
            repository.markCompleted(request.requestId(), merchantId.get());
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "AIOSNova has already created this merchant. Reload the page to see its current status.");
        }
    }

    private OnboardingRequestRecord requireCompleted(String requestId) {
        OnboardingRequestRecord request = find(requestId);
        if (!isCompleted(request)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "AIOSNova has not created this merchant yet.");
        }
        return request;
    }

    private OnboardingRequestRecord find(String requestId) {
        return repository.findRecord(requestId).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "This request does not exist or was deleted."));
    }

    private AiosnovaOnboardingService requireAiosnova() {
        return aiosnova.orElseThrow(() -> new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "The AIOSNova connection is turned off."));
    }

    private CreateMerchantPayload payloadOf(OnboardingRequestRecord request) {
        return json.readValue(request.payloadJson(), CreateMerchantPayload.class);
    }

    private static boolean isCompleted(OnboardingRequestRecord request) {
        return "COMPLETED".equals(request.status()) && request.aiosnovaMerchantId() != null;
    }

    private static ResponseStatusException stale() {
        return new ResponseStatusException(
                HttpStatus.CONFLICT, "This request has changed. Reload the page and try again.");
    }

    private static Map<String, Change> changes(CreateMerchantPayload before, CreateMerchantPayload after) {
        Map<String, Change> changes = new LinkedHashMap<>();
        addChange(changes, "merchantName", before.merchantName(), after.merchantName());
        addChange(changes, "ownerName", before.owner().fullName(), after.owner().fullName());
        addChange(changes, "ownerEmail", before.owner().email(), after.owner().email());
        addChange(changes, "ownerPhone", before.owner().phone(), after.owner().phone());
        addChange(changes, "organization", organization(before), organization(after));
        return changes;
    }

    private static void addChange(Map<String, Change> changes, String field, String before, String after) {
        if (!Objects.equals(before, after)) {
            changes.put(field, new Change(before, after));
        }
    }

    private static String organization(CreateMerchantPayload payload) {
        var parts = new java.util.ArrayList<String>();
        for (Group group : payload.groups()) {
            parts.add(group.name() + " [" + companies(group.companies()) + "]");
        }
        if (!payload.independentCompanies().isEmpty()) {
            parts.add(companies(payload.independentCompanies()));
        }
        return String.join("; ", parts);
    }

    private static String companies(List<Company> companies) {
        return String.join(", ", companies.stream()
                .map(company -> company.name() + " (" + company.code() + ")").toList());
    }

    /** {@code owner} is left out when it must not change, as it cannot once the Owner has activated. */
    public record UpdateRequest(
            int version,
            String merchantName,
            Owner owner,
            List<Group> groups,
            List<Company> independentCompanies
    ) {}

    public record OnboardingRequestDetail(
            String requestId,
            CreateMerchantPayload payload,
            String status,
            String aiosnovaMerchantId,
            String failureReason,
            int version,
            String createdBy,
            Instant createdAt,
            List<AdminAuditRepository.Entry> history
    ) {}
}
