package com.aiosnova.mainaios.onboarding;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.aiosnova.mainaios.audit.AdminAuditRepository;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Company;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Group;
import com.aiosnova.mainaios.onboarding.CreateMerchantPayload.Owner;
import com.aiosnova.mainaios.onboarding.OnboardingRequestChangeService.UpdateRequest;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OnboardingRequestChangeTest {
    private static final Owner OWNER = new Owner("Owner", "owner@example.test", "0123456789");
    private static final Owner OTHER = new Owner("Owner", "other@example.test", "0123456789");
    private static final List<Group> GROUPS = List.of(new Group("Group", List.of()));
    private static final String ORGANIZATION = "{\"groups\":[{\"id\":\"g1\",\"name\":\"Group\",\"companies\":[]}],"
            + "\"independentCompanies\":[{\"code\":\"C1\",\"name\":\"Company\"}]}";
    private static final List<Company> COMPANIES = List.of(new Company("C1", "Company"));

    private final JsonMapper json = JsonMapper.builder().build();
    private final TestRepository repository = new TestRepository();
    private final List<String> audited = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private int answerStatus = 200;
    private String answer = "{\"merchantId\":null}";
    private HttpServer aiosnova;

    @BeforeEach
    void startAiosnova() throws Exception {
        aiosnova = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        aiosnova.createContext("/merchants", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("X-Main-Admin-Id") + " " + body);
            boolean creating = exchange.getRequestMethod().equals("POST")
                    && exchange.getRequestURI().getPath().equals("/merchants");
            byte[] bytes = (creating ? "{\"merchantId\":\"created\"}" : answer).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(creating ? 200 : answerStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        aiosnova.start();
    }

    @AfterEach
    void stopAiosnova() {
        aiosnova.stop(0);
    }

    @Test
    void aPendingRequestCanBeEditedInFullAndIsSubmittedAgain() {
        repository.save("PENDING", null);

        var result = service().update(7, "r1", new UpdateRequest(0, "Renamed", OTHER, List.of(), COMPANIES));

        assertEquals("COMPLETED", result.status());
        assertTrue(calls.getFirst().startsWith("GET /merchants?requestId=r1"));
        assertTrue(calls.getLast().contains("Renamed") && calls.getLast().contains("C1"));
        assertEquals(List.of("REQUEST_EDITED [merchantName, organization, ownerEmail]"), audited);
    }

    @Test
    void aPendingRequestThatWasCreatedAfterAllIsNotChanged() {
        repository.save("PENDING", null);
        answer = "{\"merchantId\":\"m1\"}";

        assertStatus(HttpStatus.CONFLICT, () -> service().delete(7, "r1"));

        assertEquals("COMPLETED", repository.record.status());
        assertFalse(repository.deleted);
        assertTrue(audited.isEmpty());
    }

    @Test
    void nothingChangesWhileAiosnovaCannotConfirm() {
        repository.save("PENDING", null);
        answerStatus = 405;

        assertStatus(HttpStatus.BAD_GATEWAY, () -> service().delete(7, "r1"));
        assertStatus(HttpStatus.BAD_GATEWAY,
                () -> service().update(7, "r1", new UpdateRequest(0, "Renamed", OWNER, GROUPS, List.of())));

        assertFalse(repository.deleted);
        assertEquals(0, repository.record.version());
    }

    @Test
    void aCompletedMerchantIsChangedInAiosnovaFirstAndRecordsWhatItHasThere() {
        repository.save("COMPLETED", "m1");
        answer = "{\"merchantId\":\"m1\",\"organization\":" + ORGANIZATION + "}";

        service().update(7, "r1", new UpdateRequest(0, "Renamed", OTHER, List.of(), COMPANIES));

        assertEquals(1, calls.size());
        assertTrue(calls.getFirst().startsWith("PUT /merchants/m1 7 "));
        assertTrue(calls.getFirst().contains("C1"));
        assertTrue(repository.record.payloadJson().contains("Renamed"));
        assertTrue(repository.record.payloadJson().contains("other@example.test"));
        assertTrue(repository.record.payloadJson().contains("\"Group\""), "A group left out is not removed");
        assertTrue(repository.record.payloadJson().contains("C1"));
        assertEquals(List.of("REQUEST_EDITED [merchantName, organization, ownerEmail]"), audited);
    }

    @Test
    void nothingIsRecordedWhenAiosnovaCannotAddCompaniesYet() {
        repository.save("COMPLETED", "m1");
        answer = "{\"merchantId\":\"m1\",\"merchantStatus\":\"active\"}";

        assertStatus(HttpStatus.BAD_GATEWAY,
                () -> service().update(7, "r1", new UpdateRequest(0, "Test", null, GROUPS, COMPANIES)));

        assertEquals(0, repository.record.version());
        assertTrue(audited.isEmpty());
    }

    @Test
    void aCompanyInUseIsGivenAsTheReason() {
        repository.save("COMPLETED", "m1");
        answerStatus = 409;
        answer = "{\"code\":\"COMPANY_IN_USE\"}";

        var refused = assertThrows(ResponseStatusException.class,
                () -> service().update(7, "r1", new UpdateRequest(0, "Test", null, GROUPS, COMPANIES)));

        assertTrue(refused.getReason().contains("already has a company"));
        assertEquals(0, repository.record.version());
    }

    @Test
    void theOrganizationComesFromAiosnova() {
        repository.save("COMPLETED", "m1");
        answer = ORGANIZATION;

        assertEquals(COMPANIES, service().organization("r1").independentCompanies());
        assertTrue(calls.getFirst().startsWith("GET /merchants/m1/organization"));

        answerStatus = 404;
        answer = "{\"status\":404}";
        assertStatus(HttpStatus.BAD_GATEWAY, () -> service().organization("r1"));
        repository.save("PENDING", null);
        assertStatus(HttpStatus.CONFLICT, () -> service().organization("r1"));
    }

    @Test
    void mainKeepsItsRecordWhenAiosnovaRefuses() {
        repository.save("COMPLETED", "m1");
        answerStatus = 409;
        answer = "{\"code\":\"OWNER_EMAIL_IN_USE\"}";

        var refused = assertThrows(ResponseStatusException.class,
                () -> service().update(7, "r1", new UpdateRequest(0, "Renamed", OTHER, null, null)));

        assertEquals(HttpStatus.CONFLICT, refused.getStatusCode());
        assertTrue(refused.getReason().contains("already has an AIOSNova account"));
        assertStatus(HttpStatus.CONFLICT, () -> service().delete(7, "r1"));
        assertStatus(HttpStatus.CONFLICT, () -> service().disable(7, "r1"));
        assertEquals(0, repository.record.version());
        assertFalse(repository.deleted);
        assertTrue(audited.isEmpty());
    }

    @Test
    void anOwnerInAnotherMerchantIsGivenAsTheReason() {
        repository.save("COMPLETED", "m1");
        answerStatus = 409;
        answer = "{\"code\":\"OWNER_IN_ANOTHER_MERCHANT\"}";

        var refused = assertThrows(ResponseStatusException.class, () -> service().delete(7, "r1"));

        assertEquals(HttpStatus.CONFLICT, refused.getStatusCode());
        assertTrue(refused.getReason().contains("belongs to another merchant"));
        assertFalse(repository.deleted);
    }

    @Test
    void aMerchantMissingInAiosnovaCanOnlyBeDeleted() {
        repository.save("COMPLETED", "m1");
        answerStatus = 404;
        answer = "{\"code\":\"MERCHANT_NOT_FOUND\"}";

        assertStatus(HttpStatus.CONFLICT, () -> service().disable(7, "r1"));
        service().delete(7, "r1");

        assertTrue(repository.deleted);
        assertEquals(List.of("REQUEST_DELETED []"), audited);
    }

    @Test
    void aMissingRouteIsNotAMissingMerchant() {
        repository.save("COMPLETED", "m1");
        answerStatus = 404;
        answer = "{\"status\":404}";

        assertStatus(HttpStatus.BAD_GATEWAY, () -> service().delete(7, "r1"));

        assertFalse(repository.deleted);
    }

    @Test
    void disablingAndEnablingAreRecorded() {
        repository.save("COMPLETED", "m1");

        service().disable(7, "r1");
        service().enable(7, "r1");

        assertTrue(calls.getFirst().startsWith("POST /merchants/m1/disable 7"));
        assertTrue(calls.getLast().startsWith("POST /merchants/m1/enable 7"));
        assertEquals(List.of("MERCHANT_DISABLED []", "MERCHANT_ENABLED []"), audited);
    }

    @Test
    void anEditBasedOnAnOldVersionIsRefused() {
        repository.save("COMPLETED", "m1");

        assertStatus(HttpStatus.CONFLICT,
                () -> service().update(7, "r1", new UpdateRequest(5, "Renamed", OWNER, null, null)));
        assertStatus(HttpStatus.BAD_REQUEST,
                () -> service().update(7, "r1", new UpdateRequest(0, " ", OWNER, null, null)));
        assertTrue(calls.isEmpty());
    }

    private static void assertStatus(HttpStatus expected, Executable call) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, call).getStatusCode());
    }

    private OnboardingRequestChangeService service() {
        var nova = Optional.of(new AiosnovaOnboardingService(
                repository, "http://127.0.0.1:" + aiosnova.getAddress().getPort(), "/merchants", "test"));
        var audit = new AdminAuditRepository(null, json) {
            @Override
            public void record(long adminUserId, String action, String requestId, Map<String, Change> changes) {
                assertEquals(7, adminUserId);
                audited.add(action + " " + changes.keySet().stream().sorted().toList());
            }
        };
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            return new OnboardingRequestChangeService(repository,
                    new MerchantOnboardingRequestService(repository, json, factory.getValidator(), nova),
                    audit, TransactionOperations.withoutTransaction(), json, nova);
        }
    }

    private class TestRepository extends MerchantOnboardingRequestRepository {
        private OnboardingRequestRecord record;
        private boolean deleted;

        TestRepository() {
            super(null);
        }

        void save(String status, String merchantId) {
            set(json.writeValueAsString(new CreateMerchantPayload("Test", OWNER, GROUPS, List.of())),
                    status, merchantId, 0);
        }

        private void set(String payload, String status, String merchantId, int version) {
            record = new OnboardingRequestRecord(
                    "r1", payload, status, merchantId, null, version, "admin@example.test", Instant.EPOCH);
        }

        @Override
        public Optional<OnboardingRequestRecord> findRecord(String requestId) {
            return Optional.of(record);
        }

        @Override
        public Optional<StoredOnboardingRequest> findByRequestId(String requestId) {
            return Optional.of(new StoredOnboardingRequest(
                    "r1", record.payloadJson(), record.status(), record.aiosnovaMerchantId(), null));
        }

        @Override
        public boolean markCompleted(String requestId, String merchantId) {
            set(record.payloadJson(), "COMPLETED", merchantId, record.version());
            return true;
        }

        @Override
        public boolean replacePayload(String requestId, String status, int version, String payloadJson) {
            set(payloadJson, record.status(), record.aiosnovaMerchantId(), version + 1);
            return true;
        }

        @Override
        public boolean markDeleted(String requestId, int version) {
            deleted = true;
            return true;
        }
    }
}
