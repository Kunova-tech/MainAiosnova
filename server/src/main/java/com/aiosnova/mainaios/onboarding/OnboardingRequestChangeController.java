package com.aiosnova.mainaios.onboarding;

import com.aiosnova.mainaios.auth.AdminSessionAuthenticationFilter;
import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.Organization;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.SubmissionResult;
import com.aiosnova.mainaios.onboarding.OnboardingRequestChangeService.OnboardingRequestDetail;
import com.aiosnova.mainaios.onboarding.OnboardingRequestChangeService.UpdateRequest;

import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** {@link AdminSessionAuthenticationFilter} turns away every request without a signed-in admin. */
@RestController
@Profile("database")
@RequestMapping("/api/admin/onboarding/requests/{requestId}")
public class OnboardingRequestChangeController {

    private final OnboardingRequestChangeService service;

    public OnboardingRequestChangeController(OnboardingRequestChangeService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<OnboardingRequestDetail> get(@PathVariable("requestId") String requestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(requestId));
    }

    @GetMapping("/organization")
    public ResponseEntity<Organization> organization(@PathVariable("requestId") String requestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.organization(requestId));
    }

    @PutMapping
    public SubmissionResult update(
            @PathVariable("requestId") String requestId,
            @RequestAttribute(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE) AuthenticatedAdminSession session,
            @RequestBody UpdateRequest update) {
        return service.update(session.adminUserId(), requestId, update);
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(
            @PathVariable("requestId") String requestId,
            @RequestAttribute(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE) AuthenticatedAdminSession session) {
        service.delete(session.adminUserId(), requestId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/disable")
    public ResponseEntity<Void> disable(
            @PathVariable("requestId") String requestId,
            @RequestAttribute(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE) AuthenticatedAdminSession session) {
        service.disable(session.adminUserId(), requestId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/enable")
    public ResponseEntity<Void> enable(
            @PathVariable("requestId") String requestId,
            @RequestAttribute(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE) AuthenticatedAdminSession session) {
        service.enable(session.adminUserId(), requestId);
        return ResponseEntity.noContent().build();
    }

    /** Reasons here are written for the admin, while Main hides the message of other errors. */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> refused(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(new ErrorResponse(exception.getReason()));
    }

    public record ErrorResponse(String message) {}
}
