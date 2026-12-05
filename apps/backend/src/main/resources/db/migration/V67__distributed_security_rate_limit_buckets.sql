-- Shared, atomic fixed-window counters for authentication and sensitive upload throttling.
-- Store only a SHA-256 bucket key; raw client IP addresses are never persisted.
CREATE TABLE api_rate_limit_buckets (
    bucket_key CHAR(64) PRIMARY KEY,
    window_started_at TIMESTAMPTZ NOT NULL,
    request_count INTEGER NOT NULL CHECK (request_count >= 0),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_api_rate_limit_buckets_expires_at
    ON api_rate_limit_buckets (expires_at);
