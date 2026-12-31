package com.aiosnova.mainaios.onboarding;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerEmailInUseTest {
    private static final String IN_USE = AiosnovaOnboardingService.OWNER_EMAIL_IN_USE;
    private static final CreateMerchantPayload PAYLOAD = new CreateMerchantPayload(
            "Test",
            new CreateMerchantPayload.Owner("Test Owner", "taken@example.test", "0123456789"),
            List.of(new CreateMerchantPayload.Group("Test Group", List.of())),
            List.of()
    );

    private final TestRepository repository = new TestRepository();
    private final List<String> received = new ArrayList<>();
    private String conflictBody = "{\"code\":\"OWNER_EMAIL_IN_USE\"}";
    private HttpServer aiosnova;

    @BeforeEach
    void startAiosnova() throws Exception {
        aiosnova = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        aiosnova.createContext("/onboarding", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(body);
            boolean taken = body.contains("taken@example.test");
            byte[] answer = (taken ? conflictBody : "{\"merchantId\":\"merchant-id\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(taken ? 409 : 200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        aiosnova.start();
    }

    @AfterEach
    void stopAiosnova() {
        aiosnova.stop(0);
    }

    @Test
    void theReasonIsSavedWithTheRequest() {
        var created = service().create(1, PAYLOAD);

        assertEquals("PENDING", created.status());
        assertEquals(IN_USE, repository.stored.failureReason());
    }

    @Test
    void anotherConflictIsNotReportedAsTheOwnerEmail() {
        conflictBody = "{\"status\":409,\"error\":\"Conflict\"}";

        service().create(1, PAYLOAD);

        assertNull(repository.stored.failureReason());
        assertStatus(HttpStatus.CONFLICT, () -> service().changeOwnerEmail(repository.stored.requestId(), "free@example.test"));
        assertTrue(repository.stored.payloadJson().contains("taken@example.test"));
    }

    @Test
    void changingTheEmailCompletesTheSameRequest() {
        var created = service().create(1, PAYLOAD);

        var result = service().changeOwnerEmail(created.requestId(), " free@example.test ");

        assertEquals(created.requestId(), result.requestId());
        assertEquals("COMPLETED", result.status());
        assertEquals("merchant-id", result.aiosnovaMerchantId());
        assertNull(repository.stored.failureReason());
        assertTrue(received.getLast().contains("\"free@example.test\""));
        assertTrue(received.getLast().contains("Test Group"));
    }

    @Test
    void anotherEmailInUseKeepsTheRequestEditable() {
        var created = service().create(1, PAYLOAD);

        var result = service().changeOwnerEmail(created.requestId(), "also.taken@example.test");

        assertEquals("PENDING", result.status());
        assertEquals(IN_USE, result.failureReason());
        assertEquals("COMPLETED", service().changeOwnerEmail(created.requestId(), "free@example.test").status());
    }

    @Test
    void anInvalidEmailChangesNothing() {
        var created = service().create(1, PAYLOAD);

        assertStatus(HttpStatus.BAD_REQUEST, () -> service().changeOwnerEmail(created.requestId(), "not-an-email"));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service().changeOwnerEmail(created.requestId(), null));
        assertEquals(IN_USE, repository.stored.failureReason());
        assertEquals(1, received.size());
    }

    @Test
    void aCompletedRequestCannotBeChanged() {
        var created = service().create(1, PAYLOAD);
        service().changeOwnerEmail(created.requestId(), "free@example.test");

        assertStatus(HttpStatus.CONFLICT, () -> service().changeOwnerEmail(created.requestId(), "other@example.test"));
        assertStatus(HttpStatus.NOT_FOUND, () -> service().changeOwnerEmail("unknown", "other@example.test"));
    }

    @Test
    void theReasonIsClearedWhenARetryHasNoAnswer() {
        var created = service().create(1, PAYLOAD);
        var nova = nova();
        aiosnova.stop(0);

        var result = nova.submit(created.requestId());

        assertEquals("PENDING", result.status());
        assertNull(result.failureReason());
        assertNull(repository.stored.failureReason());
    }

    private static void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable call) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, call).getStatusCode());
    }

    private AiosnovaOnboardingService nova() {
        return new AiosnovaOnboardingService(
                repository, "http://127.0.0.1:" + aiosnova.getAddress().getPort(), "/onboarding", "test");
    }

    private MerchantOnboardingRequestService service() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            return new MerchantOnboardingRequestService(
                    repository, JsonMapper.builder().build(), factory.getValidator(), Optional.of(nova()));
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

        @Override
        public Optional<StoredOnboardingRequest> findByRequestId(String requestId) {
            return Optional.ofNullable(stored).filter(request -> request.requestId().equals(requestId));
        }

        @Override
        public boolean markCompleted(String requestId, String merchantId) {
            stored = new StoredOnboardingRequest(requestId, stored.payloadJson(), "COMPLETED", merchantId, null);
            return true;
        }

        @Override
        public void setFailureReason(String requestId, String failureReason) {
            stored = new StoredOnboardingRequest(requestId, stored.payloadJson(), stored.status(), null, failureReason);
        }

        @Override
        public boolean replaceRejectedPayload(String requestId, String failureReason, String payloadJson) {
            if (!failureReason.equals(stored.failureReason())) return false;
            stored = new StoredOnboardingRequest(requestId, payloadJson, "PENDING", null, null);
            return true;
        }
    }
}
