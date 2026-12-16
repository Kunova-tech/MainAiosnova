ALTER TABLE merchant_onboarding_requests

    ADD COLUMN merchant_name VARCHAR(255)
        GENERATED ALWAYS AS (
            JSON_UNQUOTE(
                JSON_EXTRACT(payload, '$.merchantName')
            )
        ) STORED
        AFTER created_by,

    ADD COLUMN owner_name VARCHAR(255)
        GENERATED ALWAYS AS (
            JSON_UNQUOTE(
                JSON_EXTRACT(payload, '$.owner.fullName')
            )
        ) STORED
        AFTER merchant_name,

    ADD COLUMN owner_email VARCHAR(255)
        GENERATED ALWAYS AS (
            JSON_UNQUOTE(
                JSON_EXTRACT(payload, '$.owner.email')
            )
        ) STORED
        AFTER owner_name,

    ADD COLUMN owner_phone VARCHAR(15)
        GENERATED ALWAYS AS (
            JSON_UNQUOTE(
                JSON_EXTRACT(payload, '$.owner.phone')
            )
        ) STORED
        AFTER owner_email,

    ADD INDEX ix_onboarding_merchant_name (
        merchant_name
    ),

    ADD INDEX ix_onboarding_owner_email (
        owner_email
    );