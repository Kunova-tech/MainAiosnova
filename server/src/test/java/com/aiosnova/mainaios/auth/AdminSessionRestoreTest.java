package com.aiosnova.mainaios.auth;

import java.time.Instant;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminSessionRestoreTest {
    private static final String TOKEN = "A".repeat(43);
    private static final String SESSION_PATH = "/api/auth/session";

    @Test
    void mfaLoginCookieRestoresSessionAndLogoutRevokesIt() throws Exception {
        var environment = new MockEnvironment().withProperty("spring.profiles.active", "local");
        var sessionCookie = new AdminSessionCookie(environment);
        var expiresAt = Instant.now().plusSeconds(3600);
        var totp = new TotpLoginService(null, null, null, null, null, null) {
            @Override
            public AdminSessionIssuer.AuthenticatedSession login(String ticket, String code) {
                return new AdminSessionIssuer.AuthenticatedSession(TOKEN, expiresAt);
            }
        };

        Optional<AdminSessionRepository> sessions = Optional.of(new InMemorySessions(expiresAt));
        var mvc = MockMvcBuilders.standaloneSetup(
                        new AuthController(null, null, totp, sessionCookie),
                        new AdminSessionController(sessions, sessionCookie, new SuperAdmins("")))
                .addFilters(new AdminSessionAuthenticationFilter(sessions, sessionCookie))
                .build();

        var login = mvc.perform(post("/api/auth/mfa/verify")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + "B".repeat(43))
                        .contentType("application/json")
                        .content("{\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Path=/main-api/auth/session")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("SameSite=Strict")))
                .andReturn().getResponse();
        assertFalse(login.getHeader(HttpHeaders.SET_COOKIE).contains("; Secure"));
        var cookie = login.getCookie(AdminSessionCookie.NAME);

        mvc.perform(get(SESSION_PATH).cookie(cookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/example").cookie(cookie).header(AdminSessionCookie.RESTORE_HEADER, "1"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(SESSION_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionToken").doesNotExist());
        mvc.perform(get(SESSION_PATH).cookie(cookie).header(AdminSessionCookie.RESTORE_HEADER, "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("admin@example.test"))
                .andExpect(jsonPath("$.sessionToken").value(TOKEN));

        mvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));
        mvc.perform(get(SESSION_PATH).cookie(new Cookie(AdminSessionCookie.NAME, TOKEN))
                        .header(AdminSessionCookie.RESTORE_HEADER, "1"))
                .andExpect(status().isUnauthorized());
    }

    private static class InMemorySessions extends AdminSessionRepository {
        private final AuthenticatedAdminSession session;
        private boolean revoked;

        InMemorySessions(Instant expiresAt) {
            super(null);
            session = new AuthenticatedAdminSession(1, 2, "admin@example.test", expiresAt);
        }

        @Override
        public Optional<AuthenticatedAdminSession> findAuthenticatedByTokenHash(String hash) {
            return !revoked && EmailOtpService.hashTicket(TOKEN).equals(hash)
                    ? Optional.of(session) : Optional.empty();
        }

        @Override
        public boolean revokeAuthenticatedSession(long sessionId) {
            if (revoked || sessionId != session.sessionId()) {
                return false;
            }
            revoked = true;
            return true;
        }
    }
}
