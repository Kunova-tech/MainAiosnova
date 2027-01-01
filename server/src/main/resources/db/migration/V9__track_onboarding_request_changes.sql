-- Deleted requests stay for the record but leave the list. version stops two admins overwriting each other.
ALTER TABLE merchant_onboarding_requests
    ADD COLUMN version INT UNSIGNED NOT NULL DEFAULT 0,
    ADD COLUMN deleted_at TIMESTAMP NULL DEFAULT NULL;
