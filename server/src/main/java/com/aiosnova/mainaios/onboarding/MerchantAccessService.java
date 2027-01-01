package com.aiosnova.mainaios.onboarding;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.aiosnova.mainaios.audit.AdminAuditRepository;
import com.aiosnova.mainaios.audit.AdminAuditRepository.Change;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.MerchantEntry;
import com.aiosnova.mainaios.onboarding.AiosnovaOnboardingService.NovaMerchant;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Lets a super admin enter any merchant in AIOSNova, including those Main did not onboard. */
@Service
@Profile("database")
public class MerchantAccessService {

    private final Optional<AiosnovaOnboardingService> aiosnova;
    private final MerchantOnboardingRequestRepository requests;
    private final AdminAuditRepository audit;

    public MerchantAccessService(
            Optional<AiosnovaOnboardingService> aiosnova,
            MerchantOnboardingRequestRepository requests,
            AdminAuditRepository audit
    ) {
        this.aiosnova = aiosnova;
        this.requests = requests;
        this.audit = audit;
    }

    public List<NovaMerchant> merchants() {
        return aiosnova().listMerchants();
    }

    /** The link works once and only for a minute. Nobody gets it unless the entry was recorded. */
    public String enter(long adminUserId, String merchantId, String groupId, String companyId) {
        MerchantEntry entry = aiosnova().openMerchant(adminUserId, merchantId, groupId, companyId);

        Map<String, Change> opened = new LinkedHashMap<>();
        opened.put("merchantName", new Change(null, entry.merchantName()));
        if (entry.targetName() != null) {
            opened.put(groupId != null ? "group" : "company", new Change(null, entry.targetName()));
        }
        audit.record(adminUserId, "MERCHANT_ENTERED",
                requests.findRequestIdByMerchantId(merchantId).orElse(null), opened);
        return entry.url();
    }

    private AiosnovaOnboardingService aiosnova() {
        return aiosnova.orElseThrow(() -> new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "The AIOSNova connection is turned off."));
    }
}
