package com.aiosnova.mainaios.onboarding;

import java.util.List;

import com.aiosnova.mainaios.auth.AdminSessionAuthenticationFilter;
import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import com.aiosnova.mainaios.auth.SuperAdmins;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.NovaMerchant;
import com.aiosnova.mainaios.onboarding.OnboardingRequestChangeController.ErrorResponse;

import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** {@link AdminSessionAuthenticationFilter} turns away every request without a signed-in admin. */
@RestController
@Profile("database")
@RequestMapping("/api/admin/merchants")
public class MerchantAccessController {

    private final MerchantAccessService service;
    private final SuperAdmins superAdmins;

    public MerchantAccessController(MerchantAccessService service, SuperAdmins superAdmins) {
        this.service = service;
        this.superAdmins = superAdmins;
    }

    @GetMapping
    public ResponseEntity<List<NovaMerchant>> list(
            @RequestAttribute(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE) AuthenticatedAdminSession session) {
        requireSuperAdmin(session);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.merchants());
    }

    @PostMapping("/{merchantId}/enter")
    public ResponseEntity<EntryLink> enter(
            @PathVariable("merchantId") String merchantId,
            @RequestAttribute(AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE) AuthenticatedAdminSession session,
            @RequestBody EntryTarget target) {
        requireSuperAdmin(session);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new EntryLink(
                service.enter(session.adminUserId(), merchantId, target.groupId(), target.companyId())));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> refused(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(new ErrorResponse(exception.getReason()));
    }

    private void requireSuperAdmin(AuthenticatedAdminSession session) {
        if (!superAdmins.includes(session.email())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can enter merchants.");
        }
    }

    /** A group, a company, or neither for the whole merchant. */
    public record EntryTarget(String groupId, String companyId) {}

    public record EntryLink(String url) {}
}
