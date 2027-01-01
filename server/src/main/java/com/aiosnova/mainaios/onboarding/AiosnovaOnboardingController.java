package com.aiosnova.mainaios.onboarding;

import java.util.Map;

import com.aiosnova.mainaios.audit.AdminAuditRepository;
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
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.OwnerInvitationStatus;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.GetMapping;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.OwnerInvitationResendResult;

@RestController
@Profile("database")
@ConditionalOnProperty(prefix = "app.aiosnova.onboarding", name = "enabled", havingValue = "true")
@RequestMapping("/api/admin/onboarding/requests")
public class AiosnovaOnboardingController {

        private final AiosnovaOnboardingService service;
        private final AdminAuditRepository audit;

        public AiosnovaOnboardingController(AiosnovaOnboardingService service, AdminAuditRepository audit) {
                this.service = service;
                this.audit = audit;
        }

        @PostMapping("/{requestId}/submit")
        public ResponseEntity<SubmissionResult> submit(
                        @PathVariable("requestId") String requestId,
                        @RequestAttribute(name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE, required = false) AuthenticatedAdminSession session) {
                if (session == null) {
                        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                                        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                                        .build();
                }

                SubmissionResult result = service.submit(requestId);
                audit.record(session.adminUserId(), "REQUEST_SUBMITTED", requestId, Map.of());
                HttpStatus status = "PENDING".equals(result.status())
                                ? HttpStatus.ACCEPTED
                                : HttpStatus.OK;

                return ResponseEntity.status(status).body(result);
        }

        @GetMapping("/{requestId}/owner-invitation")
        public ResponseEntity<OwnerInvitationStatus> ownerInvitationStatus(
                        @PathVariable("requestId") String requestId,
                        @RequestAttribute(name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE, required = false) AuthenticatedAdminSession session) {
                if (session == null) {
                        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                                        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                                        .build();
                }

                return ResponseEntity.ok()
                                .cacheControl(CacheControl.noStore())
                                .body(service.getOwnerInvitationStatus(requestId));
        }

        @PostMapping("/{requestId}/owner-invitation/resend")
        public ResponseEntity<OwnerInvitationResendResult> resendOwnerInvitation(
                        @PathVariable("requestId") String requestId,
                        @RequestAttribute(name = AdminSessionAuthenticationFilter.SESSION_ATTRIBUTE, required = false) AuthenticatedAdminSession session) {
                if (session == null) {
                        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                                        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                                        .build();
                }

                OwnerInvitationResendResult result = service.resendOwnerInvitation(requestId);
                audit.record(session.adminUserId(), "INVITATION_RESENT", requestId, Map.of());
                HttpStatus responseStatus = "pending".equals(result.invitationStatus())
                                ? HttpStatus.ACCEPTED
                                : HttpStatus.OK;

                return ResponseEntity.status(responseStatus)
                                .cacheControl(CacheControl.noStore())
                                .body(result);
        }
}