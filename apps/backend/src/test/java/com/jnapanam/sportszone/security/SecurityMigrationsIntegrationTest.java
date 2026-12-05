package com.jnapanam.sportszone.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class SecurityMigrationsIntegrationTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void sharedRateLimitAndRefreshFamilyMigrationsAreAppliedInVersionOrder() {
        assertThat(tableExists("api_rate_limit_buckets")).isTrue();
        assertThat(columnExists("refresh_tokens", "family_id")).isTrue();
        assertThat(columnExists("refresh_tokens", "family_expires_at")).isTrue();

        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history
                where version in ('67','68') and success=true
                """, Integer.class)).isEqualTo(2);
    }

    private boolean tableExists(String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1 from information_schema.tables
                    where table_schema='public' and table_name=?
                )
                """, Boolean.class, table));
    }

    private boolean columnExists(String table, String column) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1 from information_schema.columns
                    where table_schema='public' and table_name=? and column_name=?
                )
                """, Boolean.class, table, column));
    }
}
