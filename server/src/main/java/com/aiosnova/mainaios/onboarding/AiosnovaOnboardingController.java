package com.aiosnova.mainaios.onboarding;

import com.aiosnova.mainaios.auth.AdminSessionAuthenticationFilter;
import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.SubmissionResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("database")
@ConditionalOnProperty(
        prefix = "app.aiosnova.onboarding",
        name = "enabled",
        havingValue = "true"
)
@RequestMapping("/api/admin/onboarding/requests")
public class AiosnovaOnboardingController {

    private final AiosnovaOnboardingService service;

    public AiosnovaOnboardingController(AiosnovaOnboardingService service) {
        this.service = service;
    }

    @PostMapping("/{requestId}/submit")
    public ResponseEntity<SubmissionResult> submit(
            @PathVariable("requestId") String requestId,
            @RequestAttribute(
                    name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE,
                    required = false
            ) AuthenticatedAdminSession session
    ) {
        if (session == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                    .build();
        }

        SubmissionResult result = service.submit(requestId);
        HttpStatus status = "PENDING".equals(result.status())
                ? HttpStatus.ACCEPTED
                : HttpStatus.OK;

        return ResponseEntity.status(status).body(result);
    }
}