ALTER TABLE admin_login_challenges
    ADD COLUMN challenge_ref CHAR(36) NULL;

UPDATE admin_login_challenges
SET challenge_ref = UUID()
WHERE challenge_ref IS NULL;

ALTER TABLE admin_login_challenges
    MODIFY COLUMN challenge_ref CHAR(36) NOT NULL,
    ADD CONSTRAINT uq_admin_login_challenges_ref UNIQUE (challenge_ref);