package com.aiosnova.mainaios.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.aiosnova.mainaios.auth.AdminLoginChallengeRepository.Challenge;
import com.aiosnova.mainaios.auth.AdminUserRepository.AdminUser;
import com.aiosnova.mainaios.mail.EmailService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("database")
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "resend")
public class EmailOtpService {

    private static final Duration OTP_TTL = Duration.ofMinutes(5);
    private static final Duration MFA_TICKET_TTL = Duration.ofMinutes(5);
    private static final int MAX_FAILED_ATTEMPTS = 5;

    private final SecureRandom random = new SecureRandom();
    private final AdminUserRepository adminUsers;
    private final AuthSecretService secrets;
    private final AdminLoginChallengeRepository challenges;
    private final AdminSessionRepository sessions;
    private final AdminMfaCredentialRepository mfaCredentials;
    private final EmailService emailService;

    public EmailOtpService(
            AdminUserRepository adminUsers,
            AuthSecretService secrets,
            AdminLoginChallengeRepository challenges,
            AdminSessionRepository sessions,
            AdminMfaCredentialRepository mfaCredentials,
            EmailService emailService
    ) {
        this.adminUsers = adminUsers;
        this.secrets = secrets;
        this.challenges = challenges;
        this.sessions = sessions;
        this.mfaCredentials = mfaCredentials;
        this.emailService = emailService;
    }

    public Optional<IssuedOtp> issue(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        return adminUsers.findActiveByEmail(email.trim())
                .flatMap(this::issueFor);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<MfaTicket> verify(String challengeRef, String code) {
        if (challengeRef == null || challengeRef.isBlank()
                || code == null || !code.matches("[0-9]{6}")) {
            return Optional.empty();
        }

        Challenge challenge = challenges.findByRef(challengeRef).orElse(null);
        if (challenge == null
                || challenge.consumed()
                || !Instant.now().isBefore(challenge.expiresAt())
                || challenge.failedAttempts() >= MAX_FAILED_ATTEMPTS) {
            return Optional.empty();
        }

        String actualHash = secrets.otpHash(challenge.challengeRef(), code);
        boolean matches = MessageDigest.isEqual(
                challenge.otpHash().getBytes(StandardCharsets.US_ASCII),
                actualHash.getBytes(StandardCharsets.US_ASCII)
        );

        if (!matches) {
            challenges.recordFailureIfUsable(
                    challenge.challengeRef(),
                    MAX_FAILED_ATTEMPTS
            );
            return Optional.empty();
        }

        // Use the same lock order as OTP replacement: admin first, challenge second.
        long adminUserId = challenge.adminUserId();
        if (!adminUsers.lockActiveById(adminUserId)) {
            return Optional.empty();
        }

        int consumed = challenges.consumeIfUsable(
                challenge.challengeRef(),
                MAX_FAILED_ATTEMPTS
        );
        if (consumed != 1) {
            return Optional.empty();
        }

        MfaNextStep nextStep = mfaCredentials.hasConfirmedCredential(adminUserId)
                ? MfaNextStep.MFA_VERIFY
                : MfaNextStep.MFA_SETUP;

        byte[] tokenBytes = new byte[32];
        random.nextBytes(tokenBytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        Instant verifiedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = verifiedAt.plus(MFA_TICKET_TTL);

        sessions.insertPendingMfa(
                adminUserId,
                hashTicket(ticket),
                verifiedAt,
                expiresAt
        );

        return Optional.of(new MfaTicket(ticket, expiresAt, nextStep));
    }

    static String hashTicket(String ticket) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(ticket.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private Optional<IssuedOtp> issueFor(AdminUser admin) {
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String challengeRef = UUID.randomUUID().toString();
        String otpHash = secrets.otpHash(challengeRef, code);
        Instant expiresAt = Instant.now()
                .truncatedTo(ChronoUnit.SECONDS)
                .plus(OTP_TTL);

        int inserted = challenges.replace(
                challengeRef,
                admin.id(),
                otpHash,
                expiresAt
        );

        if (inserted == 0) {
            return Optional.empty();
        }

        emailService.send(
                admin.email(),
                "Your AIOS Main verification code",
                "Your verification code is: " + code
                        + "\nIt expires in " + OTP_TTL.toMinutes() + " minutes."
        );

        return Optional.of(new IssuedOtp(
                challengeRef,
                admin.email(),
                code,
                expiresAt
        ));
    }

    public enum MfaNextStep {
        MFA_SETUP,
        MFA_VERIFY
    }

    public record IssuedOtp(String challengeRef, String email, String code, Instant expiresAt) {
        @Override
        public String toString() {
            return "IssuedOtp[expiresAt=" + expiresAt + "]";
        }
    }

    public record MfaTicket(String ticket, Instant expiresAt, MfaNextStep nextStep) {
        @Override
        public String toString() {
            return "MfaTicket[expiresAt=" + expiresAt + ", nextStep=" + nextStep + "]";
        }
    }
}