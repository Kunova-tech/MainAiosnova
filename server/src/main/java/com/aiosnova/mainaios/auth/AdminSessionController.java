package com.aiosnova.mainaios.auth;

import java.time.Instant;
import java.util.Optional;

import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminSessionController {

    private final Optional<AdminSessionRepository> sessions;
    private final AdminSessionCookie sessionCookie;
    private final SuperAdmins superAdmins;

    public AdminSessionController(
            Optional<AdminSessionRepository> sessions,
            AdminSessionCookie sessionCookie,
            SuperAdmins superAdmins
    ) {
        this.sessions = sessions;
        this.sessionCookie = sessionCookie;
        this.superAdmins = superAdmins;
    }

    @GetMapping("/api/auth/session")
    public ResponseEntity<SessionResponse> getSession(
            @RequestAttribute(
                    name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE,
                    required = false
            ) AuthenticatedAdminSession session,
            @RequestAttribute(name = AdminSessionAuthenticationFilter.RESTORED_TOKEN_ATTRIBUTE,
                    required = false) String restoredToken
    ) {
        if (session == null) {
            return unauthorized();
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new SessionResponse(
                        session.adminUserId(),
                        session.email(),
                        session.expiresAt(),
                        superAdmins.includes(session.email()),
                        restoredToken
                ));
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(
            @RequestAttribute(
                    name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE,
                    required = false
            ) AuthenticatedAdminSession session,
            HttpServletRequest request
    ) {
        if (session == null) {
            return unauthorized();
        }

        boolean revoked = sessions
                .map(repository -> repository.revokeAuthenticatedSession(session.sessionId()))
                .orElse(false);

        var response = revoked ? ResponseEntity.noContent()
                : ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return response
                .header(HttpHeaders.SET_COOKIE, sessionCookie.clear(request))
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private static <T> ResponseEntity<T> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .cacheControl(CacheControl.noStore())
                .build();
    }

    public record SessionResponse(
            long adminUserId,
            String email,
            Instant expiresAt,
            boolean superAdmin,
            @JsonInclude(JsonInclude.Include.NON_NULL) String sessionToken
    ) {}
}
