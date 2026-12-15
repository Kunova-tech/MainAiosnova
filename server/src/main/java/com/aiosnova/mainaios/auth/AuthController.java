package com.aiosnova.mainaios.auth;

import java.time.Instant;
import java.util.UUID;

import com.aiosnova.mainaios.auth.AdminSessionIssuer.AuthenticatedSession;
import com.aiosnova.mainaios.auth.EmailOtpService.MfaNextStep;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Profile("database & local")
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "resend")
public class AuthController {

    private static final java.util.regex.Pattern BEARER_TICKET =
            java.util.regex.Pattern.compile("(?i)Bearer +([A-Za-z0-9_-]{43})");

    private final EmailOtpService emailOtpService;
    private final TotpSetupService totpSetupService;
    private final TotpLoginService totpLoginService;
    private final AdminSessionCookie sessionCookie;

    public AuthController(
            EmailOtpService emailOtpService,
            TotpSetupService totpSetupService,
            TotpLoginService totpLoginService,
            AdminSessionCookie sessionCookie
    ) {
        this.emailOtpService = emailOtpService;
        this.totpSetupService = totpSetupService;
        this.totpLoginService = totpLoginService;
        this.sessionCookie = sessionCookie;
    }

    @PostMapping("/login/tac/send")
    public ResponseEntity<SendOtpResponse> sendOtp(
            @Valid @RequestBody SendOtpRequest request
    ) {
        String challengeRef = emailOtpService.issue(request.email())
                .map(EmailOtpService.IssuedOtp::challengeRef)
                .orElseGet(() -> UUID.randomUUID().toString());

        return ResponseEntity.accepted()
                .body(new SendOtpResponse(
                        challengeRef,
                        "If the account is eligible, a verification code will be sent。"
                ));
    }

    @PostMapping("/login/tac/verify")
    public ResponseEntity<VerifyOtpResponse> verifyOtp(
            @Valid @RequestBody VerifyOtpRequest request
    ) {
        return emailOtpService.verify(request.challengeRef().toString(), request.code())
                .map(result -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(new VerifyOtpResponse(
                                result.ticket(),
                                result.expiresAt(),
                                result.nextStep()
                        )))
                .orElseGet(() -> ResponseEntity.badRequest().build());
    }

    @PostMapping("/mfa/setup")
    public ResponseEntity<MfaSetupResponse> setupMfa(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, defaultValue = "") String authorization
    ) {
        var bearer = BEARER_TICKET.matcher(authorization);
        if (!bearer.matches()) {
            return invalidBearer();
        }

        String qrCodeSvg = totpSetupService.setup(bearer.group(1));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new MfaSetupResponse(qrCodeSvg));
    }

    @PostMapping("/mfa/setup/confirm")
    public ResponseEntity<AuthenticatedSession> confirmMfaSetup(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, defaultValue = "") String authorization,
            @Valid @RequestBody MfaSetupConfirmRequest request,
            HttpServletRequest httpRequest
    ) {
        var bearer = BEARER_TICKET.matcher(authorization);
        if (!bearer.matches()) {
            return invalidBearer();
        }

        AuthenticatedSession session = totpSetupService.confirm(bearer.group(1), request.code());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookie.issue(httpRequest, session))
                .body(session);
    }

    @PostMapping("/mfa/verify")
    public ResponseEntity<AuthenticatedSession> verifyMfa(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, defaultValue = "") String authorization,
            @Valid @RequestBody MfaVerifyRequest request,
            HttpServletRequest httpRequest
    ) {
        var bearer = BEARER_TICKET.matcher(authorization);
        if (!bearer.matches()) {
            return invalidBearer();
        }

        AuthenticatedSession session = totpLoginService.login(bearer.group(1), request.code());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookie.issue(httpRequest, session))
                .body(session);
    }

    private static <T> ResponseEntity<T> invalidBearer() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }

    public record SendOtpRequest(
            @NotBlank @Email @Size(max = 254) String email
    ) {}

    public record SendOtpResponse(String challengeRef, String message) {}

    public record VerifyOtpRequest(
            @NotNull UUID challengeRef,
            @NotBlank @Pattern(regexp = "[0-9]{6}") String code
    ) {}

    public record VerifyOtpResponse(String ticket, Instant expiresAt, MfaNextStep nextStep) {
        @Override
        public String toString() {
            return "VerifyOtpResponse[expiresAt=" + expiresAt + ", nextStep=" + nextStep + "]";
        }
    }

    public record MfaSetupResponse(String qrCodeSvg) {
        @Override
        public String toString() {
            return "MfaSetupResponse[qrCodeSvg=redacted]";
        }
    }

    public record MfaSetupConfirmRequest(
            @NotBlank @Pattern(regexp = "[0-9]{6}") String code
    ) {}

    public record MfaVerifyRequest(
            @NotBlank @Pattern(regexp = "[0-9]{6}") String code
    ) {}
}
