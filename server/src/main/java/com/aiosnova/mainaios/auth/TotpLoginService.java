package com.aiosnova.mainaios.auth;

import java.security.GeneralSecurityException;

import com.aiosnova.mainaios.auth.AdminMfaCredentialRepository.MfaCredential;
import com.aiosnova.mainaios.auth.AdminSessionRepository.PendingMfaSession;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.aiosnova.mainaios.auth.AdminSessionIssuer.AuthenticatedSession;

@Service
@Profile("database")
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "resend")
public class TotpLoginService {

    private final AdminSessionIssuer sessionIssuer;
    private final TotpSetupService totpSetupService;
    private final AdminMfaCredentialRepository credentials;
    private final AdminSessionRepository sessions;
    private final AuthSecretService secrets;
    private final TotpService totpService;

    public TotpLoginService(
            TotpSetupService totpSetupService,
            AdminMfaCredentialRepository credentials,
            AdminSessionRepository sessions,
            AuthSecretService secrets,
            TotpService totpService,
            AdminSessionIssuer sessionIssuer) {
        this.totpSetupService = totpSetupService;
        this.credentials = credentials;
        this.sessions = sessions;
        this.secrets = secrets;
        this.totpService = totpService;
        this.sessionIssuer = sessionIssuer;
    }

    @Transactional
    public AuthenticatedSession login(String ticket, String code) {
        PendingMfaSession pending = totpSetupService.lockPendingSession(ticket);
        long adminUserId = pending.adminUserId();

        MfaCredential credential = credentials.findByAdminUserIdForUpdate(adminUserId)
                .filter(result -> result.confirmedAt() != null)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT, "TOTP setup is required"));

        byte[] secret = secrets.decryptTotpSecret(adminUserId, credential.encryptedSecret());
        Long lastAccepted = credential.lastAcceptedTimeStep();
        long lastCounter = lastAccepted == null ? -1L : lastAccepted;

        long acceptedTimeStep;
        try {
            acceptedTimeStep = totpService.verify(secret, code, lastCounter);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Failed to verify TOTP code", exception);
        }

        if (acceptedTimeStep < 0
                || !credentials.advanceAcceptedTimeStep(adminUserId, acceptedTimeStep)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid TOTP code");
        }

        if (!sessions.revokePendingMfaSession(pending.sessionId())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        return sessionIssuer.issue(adminUserId, pending.otpVerifiedAt());
    }

}