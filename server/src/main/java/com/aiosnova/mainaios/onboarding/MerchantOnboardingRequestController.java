package com.aiosnova.mainaios.onboarding;

import java.util.List;
import java.util.Map;

import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestRepository.OnboardingRequestSummary;
import com.aiosnova.mainaios.audit.AdminAuditRepository;
import com.aiosnova.mainaios.auth.AdminSessionAuthenticationFilter;
import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.SubmissionResult;
import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestService.CreatedOnboardingRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("database")
@RequestMapping("/api/admin/onboarding/requests")
public class MerchantOnboardingRequestController {

    private final MerchantOnboardingRequestService service;
    private final OnboardingRequestChangeService changes;
    private final AdminAuditRepository audit;

    public MerchantOnboardingRequestController(
            MerchantOnboardingRequestService service,
            OnboardingRequestChangeService changes,
            AdminAuditRepository audit) {
        this.service = service;
        this.changes = changes;
        this.audit = audit;
    }

    @PostMapping
    public ResponseEntity<CreatedOnboardingRequest> create(
            @RequestAttribute(name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE, required = false) AuthenticatedAdminSession session,
            @RequestBody CreateMerchantPayload payload) {
        if (session == null) {
            return unauthorized();
        }

        CreatedOnboardingRequest request = service.create(session.adminUserId(), payload);
        audit.record(session.adminUserId(), "REQUEST_CREATED", request.requestId(), Map.of());
        return ResponseEntity.status(HttpStatus.CREATED).body(request);
    }

    @GetMapping
    public ResponseEntity<List<OnboardingRequestSummary>> list(
            @RequestAttribute(name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE, required = false) AuthenticatedAdminSession session) {
        if (session == null) {
            return unauthorized();
        }

        return ResponseEntity.ok(service.list());
    }

    @PostMapping("/{requestId}/owner-email")
    public ResponseEntity<SubmissionResult> changeOwnerEmail(
            @PathVariable("requestId") String requestId,
            @RequestAttribute(name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE, required = false) AuthenticatedAdminSession session,
            @RequestBody OwnerEmailChange change) {
        if (session == null) {
            return unauthorized();
        }

        return ResponseEntity.ok(changes.changeOwnerEmail(
                session.adminUserId(), requestId, change.ownerEmail()));
    }

    public record OwnerEmailChange(String ownerEmail) {}

    private static <T> ResponseEntity<T> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }
}
