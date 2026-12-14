package com.aiosnova.mainaios.auth;

import java.security.GeneralSecurityException;

import com.aiosnova.mainaios.auth.AdminMfaCredentialRepository.MfaCredential;
import com.aiosnova.mainaios.auth.AdminSessionIssuer.AuthenticatedSession;
import com.aiosnova.mainaios.auth.AdminSessionRepository.PendingMfaSession;
import com.google.zxing.WriterException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("database")
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "resend")
public class TotpSetupService {

    private final AdminSessionRepository sessions;
    private final AdminUserRepository adminUsers;
    private final AdminMfaCredentialRepository credentials;
    private final AuthSecretService secrets;
    private final TotpService totpService;
    private final AdminSessionIssuer sessionIssuer;

    public TotpSetupService(
            AdminSessionRepository sessions,
            AdminUserRepository adminUsers,
            AdminMfaCredentialRepository credentials,
            AuthSecretService secrets,
            TotpService totpService,
            AdminSessionIssuer sessionIssuer
    ) {
        this.sessions = sessions;
        this.adminUsers = adminUsers;
        this.credentials = credentials;
        this.secrets = secrets;
        this.totpService = totpService;
        this.sessionIssuer = sessionIssuer;
    }

    @Transactional
    public String setup(String ticket) {
        PendingMfaSession session = lockPendingSession(ticket);
        long adminUserId = session.adminUserId();

        MfaCredential credential = credentials.findByAdminUserIdForUpdate(adminUserId)
                .orElse(null);

        byte[] secret;
        if (credential == null) {
            secret = totpService.createSecret();
            credentials.insertPending(
                    adminUserId, secrets.encryptTotpSecret(adminUserId, secret)
            );
        } else {
            if (credential.confirmedAt() != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "TOTP is already set up");
            }
            secret = secrets.decryptTotpSecret(adminUserId, credential.encryptedSecret());
        }

        try {
            return totpService.setup(secret, session.email()).qrCodeSvg();
        } catch (WriterException exception) {
            throw new IllegalStateException("Failed to render TOTP setup QR code", exception);
        }
    }

    @Transactional
    public AuthenticatedSession confirm(String ticket, String code) {
        PendingMfaSession session = lockPendingSession(ticket);
        long adminUserId = session.adminUserId();

        MfaCredential credential = credentials.findByAdminUserIdForUpdate(adminUserId)
                .filter(result -> result.confirmedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT, "No pending TOTP setup"
                ));

        byte[] secret = secrets.decryptTotpSecret(adminUserId, credential.encryptedSecret());

        long acceptedTimeStep;
        try {
            acceptedTimeStep = totpService.verify(secret, code, -1);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Failed to verify TOTP code", exception);
        }

        if (acceptedTimeStep < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid TOTP code");
        }

        if (!credentials.confirmPending(adminUserId, acceptedTimeStep)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No pending TOTP setup");
        }

        if (!sessions.revokePendingMfaSession(session.sessionId())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        return sessionIssuer.issue(adminUserId, session.otpVerifiedAt());
    }

    PendingMfaSession lockPendingSession(String ticket) {
        String tokenHash = EmailOtpService.hashTicket(ticket);
        PendingMfaSession session = sessions.findPendingMfaByTokenHash(tokenHash)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));

        if (!adminUsers.lockActiveById(session.adminUserId())
                || !sessions.lockPendingMfaSession(session.sessionId(), tokenHash)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        return session;
    }
}