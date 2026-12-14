package com.aiosnova.mainaios.onboarding;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Company;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Group;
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

    private static final Logger log = LoggerFactory.getLogger(MerchantOnboardingRequestService.class);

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

    public CreatedOnboardingRequest create(long adminUserId, CreateMerchantPayload payload) {
        validate(payload);

        String requestId = UUID.randomUUID().toString();
        String payloadJson = jsonMapper.writeValueAsString(payload);

        repository.insertPending(requestId, adminUserId, payloadJson);
        String status = aiosnova.map(service -> submitCreatedRequest(service, requestId)).orElse("PENDING");
        return new CreatedOnboardingRequest(requestId, payload, status);
    }

    private String submitCreatedRequest(AiosnovaOnboardingService service, String requestId) {
        try {
            return service.submit(requestId).status();
        } catch (ResponseStatusException exception) {
            var status = exception.getStatusCode();
            if (!HttpStatus.BAD_GATEWAY.equals(status) && !HttpStatus.CONFLICT.equals(status)) {
                throw exception;
            }

            log.warn("Onboarding request saved for retry: requestId={}, submissionStatus={}",
                    requestId, status.value());
            return "PENDING";
        }
    }

    public List<CreatedOnboardingRequest> list() {
        return repository.findAll().stream()
                .map(row -> new CreatedOnboardingRequest(
                        row.requestId(),
                        jsonMapper.readValue(row.payloadJson(), CreateMerchantPayload.class),
                        row.status()
                ))
                .toList();
    }

    private void validate(CreateMerchantPayload payload) {
        if (payload == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }

        Set<ConstraintViolation<CreateMerchantPayload>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            ConstraintViolation<CreateMerchantPayload> violation = violations.iterator().next();
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    violation.getPropertyPath() + " " + violation.getMessage()
            );
        }

        if (payload.groups().isEmpty() && payload.independentCompanies().isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Add at least one Group or Company"
            );
        }

        Set<String> groupNames = new HashSet<>();
        Set<String> companyCodes = new HashSet<>();

        for (Group group : payload.groups()) {
            if (!groupNames.add(normalize(group.name()))) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Duplicate Group Name: " + group.name()
                );
            }

            for (Company company : group.companies()) {
                addCompanyCode(company, companyCodes);
            }
        }

        for (Company company : payload.independentCompanies()) {
            addCompanyCode(company, companyCodes);
        }
    }

    private static void addCompanyCode(Company company, Set<String> companyCodes) {
        if (!companyCodes.add(normalize(company.code()))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Duplicate Company Code: " + company.code()
            );
        }
    }

    private static String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    public record CreatedOnboardingRequest(
            String requestId,
            CreateMerchantPayload payload,
            String status
    ) {}
}
