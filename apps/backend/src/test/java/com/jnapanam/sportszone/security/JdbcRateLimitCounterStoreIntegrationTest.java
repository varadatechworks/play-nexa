package com.jnapanam.sportszone.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class JdbcRateLimitCounterStoreIntegrationTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void independentStoreInstancesShareAtomicCountersAndResetExpiredWindows() throws Exception {
        String key = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        RateLimitCounterStore firstReplica = new JdbcRateLimitCounterStore(jdbc);
        RateLimitCounterStore secondReplica = new JdbcRateLimitCounterStore(jdbc);

        assertThat(firstReplica.increment(key)).isEqualTo(1);
        assertThat(secondReplica.increment(key)).isEqualTo(2);

        jdbc.update("update api_rate_limit_buckets set window_started_at=current_timestamp - interval '2 minutes' where bucket_key=?", key);
        assertThat(secondReplica.increment(key)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select request_count from api_rate_limit_buckets where bucket_key=?", Integer.class, key))
                .isEqualTo(1);
    }

    @Test
    void expiredCounterRowsAreRemovedByCleanup() throws Exception {
        String key = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        jdbc.update("""
                insert into api_rate_limit_buckets(bucket_key,window_started_at,request_count,expires_at)
                values(?,current_timestamp - interval '5 minutes',1,current_timestamp - interval '1 minute')
                """, key);

        new JdbcRateLimitCounterStore(jdbc).cleanupExpired();

        assertThat(jdbc.queryForObject("select count(*) from api_rate_limit_buckets where bucket_key=?",
                Integer.class, key)).isZero();
    }
}
