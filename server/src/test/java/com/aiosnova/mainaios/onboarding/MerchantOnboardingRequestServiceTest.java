package com.aiosnova.mainaios.onboarding;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.SubmissionResult;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MerchantOnboardingRequestServiceTest {
    private static final CreateMerchantPayload PAYLOAD = new CreateMerchantPayload(
            "Auto submit test",
            new CreateMerchantPayload.Owner("Test Owner", "owner@example.test", "0123456789"),
            List.of(new CreateMerchantPayload.Group("Test Group", List.of())),
            List.of()
    );

    private final TestRepository repository = new TestRepository();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void savesTheApplicationBeforeSubmittingAndReturnsCompleted() {
        var result = createWithSubmission(requestId -> new SubmissionResult(requestId, "COMPLETED", "merchant-id", null));
        assertEquals(repository.stored.requestId(), result.requestId());
        assertEquals("COMPLETED", result.status());
    }

    @Test
    void aPendingSubmissionReturnsTheSavedApplicationForRetry() {
        var result = createWithSubmission(requestId -> new SubmissionResult(requestId, "PENDING", null, null));
        assertEquals(repository.stored.requestId(), result.requestId());
        assertEquals("PENDING", result.status());
    }

    @Test
    void aGatewayFailureReturnsTheSavedApplicationForRetry() {
        var result = createWithSubmission(requestId -> {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        });
        assertEquals(repository.stored.requestId(), result.requestId());
        assertEquals("PENDING", result.status());
    }

    private MerchantOnboardingRequestService.CreatedOnboardingRequest createWithSubmission(
            Function<String, SubmissionResult> submission
    ) {
        var nova = new AiosnovaOnboardingService(repository, "http://localhost", "/onboarding", "test") {
            @Override
            public SubmissionResult submit(String requestId) {
                assertEquals(repository.stored.requestId(), requestId);
                assertEquals(PAYLOAD, jsonMapper.readValue(repository.stored.payloadJson(), CreateMerchantPayload.class));
                return submission.apply(requestId);
            }
        };

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            return new MerchantOnboardingRequestService(repository, jsonMapper, factory.getValidator(), Optional.of(nova))
                    .create(1, PAYLOAD);
        }
    }

    private static class TestRepository extends MerchantOnboardingRequestRepository {
        private StoredOnboardingRequest stored;

        TestRepository() {
            super(null);
        }

        @Override
        public void insertPending(String requestId, long adminUserId, String payloadJson) {
            stored = new StoredOnboardingRequest(requestId, payloadJson, "PENDING", null, null);
        }
    }
}
