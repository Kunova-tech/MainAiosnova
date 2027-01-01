package com.aiosnova.mainaios.onboarding;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.SubmissionResult;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Company;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Group;
import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestRepository.OnboardingRequestSummary;
import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestRepository.StoredOnboardingRequest;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("database")
public class MerchantOnboardingRequestService {

    private static final Logger log =
            LoggerFactory.getLogger(MerchantOnboardingRequestService.class);

    private static final Pattern EMAIL_LOCAL_PATTERN =
            Pattern.compile(
                    "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+$"
            );

    private static final Pattern EMAIL_DOMAIN_LABEL_PATTERN =
            Pattern.compile(
                    "^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$"
            );

    private final MerchantOnboardingRequestRepository repository;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final Optional<AiosnovaOnboardingService> aiosnova;

    public MerchantOnboardingRequestService(
            MerchantOnboardingRequestRepository repository,
            JsonMapper jsonMapper,
            Validator validator,
            Optional<AiosnovaOnboardingService> aiosnova
    ) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.aiosnova = aiosnova;
    }

    public CreatedOnboardingRequest create(
            long adminUserId,
            CreateMerchantPayload payload
    ) {
        validate(payload);

        String requestId = UUID.randomUUID().toString();
        String payloadJson = jsonMapper.writeValueAsString(payload);

        repository.insertPending(
                requestId,
                adminUserId,
                payloadJson
        );

        String status = aiosnova
                .map(service -> submitSavedRequest(service, requestId).status())
                .orElse("PENDING");

        return new CreatedOnboardingRequest(
                requestId,
                payload,
                status
        );
    }

    /** Changes an Owner email that AIOSNova turned down as already in use, then submits again. */
    public SubmissionResult changeOwnerEmail(String requestId, String ownerEmail) {
        StoredOnboardingRequest stored = repository.findByRequestId(requestId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Onboarding request not found"));

        CreateMerchantPayload current =
                jsonMapper.readValue(stored.payloadJson(), CreateMerchantPayload.class);
        CreateMerchantPayload.Owner owner = current.owner();
        CreateMerchantPayload changed = new CreateMerchantPayload(
                current.merchantName(),
                new CreateMerchantPayload.Owner(owner.fullName(), ownerEmail, owner.phone()),
                current.groups(),
                current.independentCompanies()
        );
        validate(changed);

        if (!repository.replaceRejectedPayload(
                requestId,
                AiosnovaOnboardingService.OWNER_EMAIL_IN_USE,
                jsonMapper.writeValueAsString(changed)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "The Owner email of this request cannot be changed");
        }

        return submitSaved(requestId);
    }

    public List<OnboardingRequestSummary> list() {
        return repository.findAll();
    }

    /** Submits a saved request again. It stays PENDING for a retry when AIOSNova does not take it. */
    SubmissionResult submitSaved(String requestId) {
        return aiosnova
                .map(service -> submitSavedRequest(service, requestId))
                .orElseGet(() -> new SubmissionResult(requestId, "PENDING", null, null));
    }

    private SubmissionResult submitSavedRequest(
            AiosnovaOnboardingService service,
            String requestId
    ) {
        try {
            return service.submit(requestId);

        } catch (ResponseStatusException exception) {
            var status = exception.getStatusCode();

            if (!HttpStatus.BAD_GATEWAY.equals(status)
                    && !HttpStatus.CONFLICT.equals(status)) {
                throw exception;
            }

            log.warn(
                    "Onboarding request saved for retry: requestId={}, submissionStatus={}",
                    requestId,
                    status.value()
            );

            return new SubmissionResult(requestId, "PENDING", null, null);
        }
    }

    void validate(CreateMerchantPayload payload) {
        if (payload == null) {
            throw badRequest("Request body is required.");
        }

        Set<ConstraintViolation<CreateMerchantPayload>> violations =
                validator.validate(payload);

        if (!violations.isEmpty()) {
            ConstraintViolation<CreateMerchantPayload> violation =
                    violations.iterator().next();

            throw badRequest(
                    violation.getPropertyPath() + " " + violation.getMessage()
            );
        }

        validateOwnerEmail(payload.owner().email());

        validateOrganizations(payload);
    }

    private static void validateOwnerEmail(String email) {
        if (email.chars().anyMatch(Character::isWhitespace)) {
            throw badRequest(
                    "Remove spaces from the email address."
            );
        }

        int at = email.indexOf('@');

        if (at <= 0
                || at != email.lastIndexOf('@')
                || at == email.length() - 1) {
            throw badRequest(
                    "Enter an email address like name@example.com."
            );
        }

        String local = email.substring(0, at);
        String domain = email.substring(at + 1);

        if (local.length() > 64) {
            throw badRequest(
                    "Use at most 64 characters before @."
            );
        }

        if (!EMAIL_LOCAL_PATTERN.matcher(local).matches()
                || local.startsWith(".")
                || local.endsWith(".")
                || local.contains("..")) {
            throw badRequest(
                    "Check the characters and dots before @."
            );
        }

        if (!domain.contains(".")) {
            throw badRequest(
                    "Enter a valid email domain, such as example.com."
            );
        }

        String[] labels = domain.split("\\.", -1);

        for (String label : labels) {
            if (!EMAIL_DOMAIN_LABEL_PATTERN.matcher(label).matches()) {
                throw badRequest(
                        "Enter a valid email domain, such as example.com."
                );
            }
        }
    }

    private static void validateOrganizations(
            CreateMerchantPayload payload
    ) {
        if (payload.groups().isEmpty()
                && payload.independentCompanies().isEmpty()) {
            throw badRequest(
                    "Add at least one Group or Company."
            );
        }

        Set<String> groupNames = new HashSet<>();
        Set<String> companyCodes = new HashSet<>();
        Set<String> companyNames = new HashSet<>();

        for (Group group : payload.groups()) {
            if (!groupNames.add(normalize(group.name()))) {
                throw badRequest(
                        "Duplicate Group Name: " + group.name()
                );
            }

            for (Company company : group.companies()) {
                validateCompany(
                        company,
                        companyCodes,
                        companyNames
                );
            }
        }

        for (Company company : payload.independentCompanies()) {
            validateCompany(
                    company,
                    companyCodes,
                    companyNames
            );
        }
    }

    private static void validateCompany(
            Company company,
            Set<String> companyCodes,
            Set<String> companyNames
    ) {
        if (!companyCodes.add(normalize(company.code()))) {
            throw badRequest(
                    "Duplicate Company Code: " + company.code()
            );
        }

        if (!companyNames.add(normalize(company.name()))) {
            throw badRequest(
                    "Duplicate Company Name: " + company.name()
            );
        }
    }

    private static String normalize(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                message
        );
    }

    public record CreatedOnboardingRequest(
            String requestId,
            CreateMerchantPayload payload,
            String status
    ) {}
}