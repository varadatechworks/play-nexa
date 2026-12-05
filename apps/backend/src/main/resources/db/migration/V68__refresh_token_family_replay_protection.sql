-- Preserve token-family lineage across refresh rotations so reuse of a revoked
-- token can revoke every active descendant in that session family.
ALTER TABLE refresh_tokens
    ADD COLUMN family_id UUID,
    ADD COLUMN family_expires_at TIMESTAMPTZ;

-- Existing sessions become independent families with a bounded absolute lifetime.
UPDATE refresh_tokens
SET family_id = id,
    family_expires_at = created_at + INTERVAL '30 days'
WHERE family_id IS NULL OR family_expires_at IS NULL;

ALTER TABLE refresh_tokens
    ALTER COLUMN family_id SET NOT NULL,
    ALTER COLUMN family_expires_at SET NOT NULL;

CREATE INDEX idx_refresh_tokens_family_active
    ON refresh_tokens (family_id)
    WHERE revoked_at IS NULL;
