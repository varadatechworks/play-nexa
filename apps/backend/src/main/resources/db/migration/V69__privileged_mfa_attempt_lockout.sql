-- Bound privileged email-MFA verification attempts and add an account-level cooldown.
ALTER TABLE privileged_mfa
    ADD COLUMN failed_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN locked_until TIMESTAMPTZ;

ALTER TABLE privileged_mfa
    ADD CONSTRAINT privileged_mfa_failed_attempts_check
    CHECK (failed_attempts BETWEEN 0 AND 4);
