package com.aiosnova.mainaios.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("database")
public class AdminSessionIssuer {

    private static final Duration SESSION_TTL = Duration.ofHours(8);

    private final SecureRandom random = new SecureRandom();
    private final AdminSessionRepository sessions;

    public AdminSessionIssuer(AdminSessionRepository sessions) {
        this.sessions = sessions;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuthenticatedSession issue(long adminUserId, Instant otpVerifiedAt) {
        byte[] tokenBytes = new byte[32];
        random.nextBytes(tokenBytes);
        String sessionToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        Instant mfaVerifiedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = mfaVerifiedAt.plus(SESSION_TTL);

        sessions.insertAuthenticated(
                adminUserId,
                EmailOtpService.hashTicket(sessionToken),
                otpVerifiedAt,
                mfaVerifiedAt,
                expiresAt
        );

        return new AuthenticatedSession(sessionToken, expiresAt);
    }

    public record AuthenticatedSession(String sessionToken, Instant expiresAt) {
        @Override
        public String toString() {
            return "AuthenticatedSession[expiresAt=" + expiresAt + "]";
        }
    }
}