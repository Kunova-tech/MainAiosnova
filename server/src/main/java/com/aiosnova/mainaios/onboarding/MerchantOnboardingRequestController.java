package com.aiosnova.mainaios.onboarding;

import java.util.List;

import com.aiosnova.mainaios.auth.AdminSessionAuthenticationFilter;
import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.aiosnova.mainaios.onboarding.MerchantOnboardingRequestService.CreatedOnboardingRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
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

    public MerchantOnboardingRequestController(MerchantOnboardingRequestService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CreatedOnboardingRequest> create(
            @RequestAttribute(
                    name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE,
                    required = false
            ) AuthenticatedAdminSession session,
            @RequestBody CreateMerchantPayload payload
    ) {
        if (session == null) {
            return unauthorized();
        }

        CreatedOnboardingRequest request = service.createPending(session.adminUserId(), payload);
        return ResponseEntity.status(HttpStatus.CREATED).body(request);
    }

    @GetMapping
    public ResponseEntity<List<CreatedOnboardingRequest>> list(
            @RequestAttribute(
                    name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE,
                    required = false
            ) AuthenticatedAdminSession session
    ) {
        if (session == null) {
            return unauthorized();
        }

        return ResponseEntity.ok(service.list());
    }

    private static <T> ResponseEntity<T> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .build();
    }
}