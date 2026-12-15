package com.aiosnova.mainaios.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
class AdminSessionCookie {
    static final String NAME = "mainaios_session";
    static final String RESTORE_HEADER = "X-Main-Session-Restore";
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    private final boolean local;

    AdminSessionCookie(Environment environment) {
        this.local = environment.matchesProfiles("local & !prod & !production");
    }

    String issue(HttpServletRequest request, AdminSessionIssuer.AuthenticatedSession session) {
        Duration remaining = Duration.between(Instant.now(), session.expiresAt());
        return build(request, session.sessionToken(), remaining.isNegative() ? Duration.ZERO : remaining);
    }

    String clear(HttpServletRequest request) {
        return build(request, "", Duration.ZERO);
    }

    private String build(HttpServletRequest request, String value, Duration maxAge) {
        boolean secure = request.isSecure() || !local || !LOOPBACK.contains(request.getServerName());
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/main-api/auth/session")
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
