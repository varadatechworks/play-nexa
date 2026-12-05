package com.jnapanam.sportszone.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** PostgreSQL atomic fixed-window counter shared by all backend replicas. */
@Component
public class JdbcRateLimitCounterStore implements RateLimitCounterStore {
    private static final String UPSERT_COUNTER = """
            INSERT INTO api_rate_limit_buckets
                (bucket_key, window_started_at, request_count, expires_at)
            VALUES (?, date_trunc('minute', CURRENT_TIMESTAMP), 1,
                    CURRENT_TIMESTAMP + INTERVAL '3 minutes')
            ON CONFLICT (bucket_key) DO UPDATE
            SET window_started_at = CASE
                    WHEN api_rate_limit_buckets.window_started_at < date_trunc('minute', CURRENT_TIMESTAMP)
                    THEN date_trunc('minute', CURRENT_TIMESTAMP)
                    ELSE api_rate_limit_buckets.window_started_at
                END,
                request_count = CASE
                    WHEN api_rate_limit_buckets.window_started_at < date_trunc('minute', CURRENT_TIMESTAMP)
                    THEN 1
                    ELSE api_rate_limit_buckets.request_count + 1
                END,
                expires_at = CURRENT_TIMESTAMP + INTERVAL '3 minutes'
            RETURNING request_count
            """;

    private final JdbcTemplate jdbc;

    public JdbcRateLimitCounterStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Integer increment(String hashedBucketKey) {
        return jdbc.queryForObject(UPSERT_COUNTER, Integer.class, hashedBucketKey);
    }

    @Override
    public void cleanupExpired() {
        jdbc.update("DELETE FROM api_rate_limit_buckets WHERE expires_at < CURRENT_TIMESTAMP");
    }
}
