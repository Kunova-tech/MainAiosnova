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
import com.aiosnova.mainaios.auth.AdminSessionAuthenticationFilter;
import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.aiosnova.mainaios.auth.SuperAdmins;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MerchantAccessTest {
    private static final String SUPER_ADMIN = "boss@example.test";
    private static final String ENTRY = """
            {"url":"https://nova.example.test/support-access#ticket=t","merchantName":"First","targetName":"Company"}
            """;

    private final List<String> calls = new ArrayList<>();
    private final List<String> audited = new ArrayList<>();
    private int answerStatus = 200;
    private String answer = ENTRY;
    private HttpServer aiosnova;
    private MockMvc mvc;

    @BeforeEach
    void start() throws Exception {
        aiosnova = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        aiosnova.createContext("/merchants", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("X-Main-Admin-Id") + " " + body);
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(answerStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        aiosnova.start();

        var requests = new MerchantOnboardingRequestRepository(null) {
            @Override
            public Optional<String> findRequestIdByMerchantId(String merchantId) {
                return "m1".equals(merchantId) ? Optional.of("r1") : Optional.empty();
            }
        };
        var audit = new AdminAuditRepository(null, JsonMapper.builder().build()) {
            @Override
            public void record(long adminUserId, String action, String requestId, Map<String, Change> changes) {
                audited.add(adminUserId + " " + action + " " + requestId + " "
                        + changes.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().to()).toList());
            }
        };
        var nova = new AiosnovaOnboardingService(
                requests, "http://127.0.0.1:" + aiosnova.getAddress().getPort(), "/merchants", "test");
        mvc = MockMvcBuilders.standaloneSetup(new MerchantAccessController(
                new MerchantAccessService(Optional.of(nova), requests, audit),
                new SuperAdmins(" Boss@Example.test , other@example.test"))).build();
    }

    @AfterEach
    void stop() {
        aiosnova.stop(0);
    }

    @Test
    void anOrdinaryAdminIsRefusedBeforeAiosnovaIsAsked() throws Exception {
        mvc.perform(as("admin@example.test", get("/api/admin/merchants"))).andExpect(status().isForbidden());
        mvc.perform(as("admin@example.test", enter("m1", "{}"))).andExpect(status().isForbidden());

        assertTrue(calls.isEmpty());
        assertTrue(audited.isEmpty());
    }

    @Test
    void aSuperAdminSeesEveryMerchant() throws Exception {
        answer = """
                [{"id":"m1","name":"First","status":"active","ownerName":"Owner","ownerEmail":"owner@example.test",
                  "groups":[{"id":"g1","name":"Group","companies":[{"id":"c1","code":"C1","name":"Company"}]}],
                  "independentCompanies":[]}]
                """;

        mvc.perform(as(SUPER_ADMIN, get("/api/admin/merchants")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].groups[0].companies[0].id").value("c1"));

        assertTrue(calls.getFirst().startsWith("GET /merchants/all "));
    }

    @Test
    void enteringIsRecordedAndReturnsTheLink() throws Exception {
        mvc.perform(as(SUPER_ADMIN, enter("m1", "{\"companyId\":\"c1\"}")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.url").value("https://nova.example.test/support-access#ticket=t"));
        mvc.perform(as(SUPER_ADMIN, enter("not-onboarded-by-main", "{\"groupId\":\"g1\"}")))
                .andExpect(status().isOk());

        assertTrue(calls.getFirst().startsWith("POST /merchants/m1/support-access 7 "));
        assertTrue(calls.getFirst().contains("\"companyId\":\"c1\""));
        assertEquals(List.of(
                "7 MERCHANT_ENTERED r1 [merchantName=First, company=Company]",
                "7 MERCHANT_ENTERED null [merchantName=First, group=Company]"), audited);
    }

    @Test
    void aRefusalIsExplainedAndNotRecorded() throws Exception {
        answerStatus = 409;
        mvc.perform(as(SUPER_ADMIN, enter("m1", "{}"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").isNotEmpty());

        // An AIOSNova that does not have this route yet.
        answerStatus = 404;
        answer = "{\"status\":404}";
        mvc.perform(as(SUPER_ADMIN, enter("m1", "{}"))).andExpect(status().isBadGateway());
        mvc.perform(as(SUPER_ADMIN, get("/api/admin/merchants"))).andExpect(status().isBadGateway());

        assertTrue(audited.isEmpty());
    }

    private static MockHttpServletRequestBuilder enter(String merchantId, String body) {
        return post("/api/admin/merchants/" + merchantId + "/enter").contentType("application/json").content(body);
    }

    private static MockHttpServletRequestBuilder as(String email, MockHttpServletRequestBuilder request) {
        return request.requestAttr(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE,
                new AuthenticatedAdminSession(1, 7, email, Instant.now().plusSeconds(60)));
    }
}
