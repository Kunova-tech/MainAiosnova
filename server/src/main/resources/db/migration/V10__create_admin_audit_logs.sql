-- Who did what in Main. Rows are only ever added.
CREATE TABLE admin_audit_logs(
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    admin_user_id BIGINT NOT NULL,
    action VARCHAR(64) NOT NULL,
    request_id CHAR(36) NULL DEFAULT NULL,
    changes JSON NULL DEFAULT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_admin_audit_request (request_id, id),
    INDEX ix_admin_audit_created (created_at),
    FOREIGN KEY (admin_user_id) REFERENCES admin_users(id)
);
