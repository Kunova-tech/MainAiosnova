-- Why AIOSNova turned the latest submission down, when an admin can fix it.
ALTER TABLE merchant_onboarding_requests
    ADD COLUMN failure_reason VARCHAR(64) NULL DEFAULT NULL
        AFTER aiosnova_merchant_id;
