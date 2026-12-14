package com.aiosnova.mainaios.onboarding;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Company;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Group;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("database")
public class MerchantOnboardingRequestService {

    private final MerchantOnboardingRequestRepository repository;
    private final JsonMapper jsonMapper;
    private final Validator validator;

    public MerchantOnboardingRequestService(
            MerchantOnboardingRequestRepository repository,
            JsonMapper jsonMapper,
            Validator validator
    ) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
    }

    public CreatedOnboardingRequest createPending(long adminUserId, CreateMerchantPayload payload) {
        validate(payload);

        String requestId = UUID.randomUUID().toString();
        String payloadJson = jsonMapper.writeValueAsString(payload);

        repository.insertPending(requestId, adminUserId, payloadJson);
        return new CreatedOnboardingRequest(requestId, payload, "PENDING");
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