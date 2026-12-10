CREATE TABLE admin_mfa_credentials(
    admin_user_id BIGINT PRIMARY KEY,
    totp_secret_encrypted VARBINARY(512) NOT NULL,
    confirmed_at TIMESTAMP NULL DEFAULT NULL,
    last_accepted_time_step BIGINT UNSIGNED DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (admin_user_id) REFERENCES admin_users(id)
)