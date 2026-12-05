package com.jnapanam.sportszone.security;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Enforces database least privilege in production. This is a dedicated-mode safety check;
 * it is also a prerequisite (not a substitute) for a future RLS-protected shared data plane.
 */
@Component
public class ProductionDatabasePrivilegeGuard implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final Environment environment;
    private final String appEnvironment;

    public ProductionDatabasePrivilegeGuard(
            JdbcTemplate jdbc,
            Environment environment,
            @Value("${APP_ENV:}") String appEnvironment) {
        this.jdbc = jdbc;
        this.environment = environment;
        this.appEnvironment = appEnvironment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!isProduction()) return;

        final Map<String, Object> role;
        try {
            role = jdbc.queryForMap("""
                    select rolsuper, rolbypassrls
                    from pg_roles
                    where rolname = current_user
                    """);
        } catch (DataAccessException ex) {
            throw new IllegalStateException(
                    "Unable to verify the production database runtime role; startup is blocked", ex);
        }

        boolean superuser = Boolean.TRUE.equals(role.get("rolsuper"));
        boolean bypassRls = Boolean.TRUE.equals(role.get("rolbypassrls"));
        if (superuser || bypassRls) {
            throw new IllegalStateException(
                    "Production database runtime role must be non-superuser and must not have BYPASSRLS");
        }

        // V67's distributed limiter is a mandatory production control. Fail startup
        // rather than accepting traffic that would later fail closed on every auth request.
        try {
            Boolean tableExists = jdbc.queryForObject(
                    "select to_regclass('public.api_rate_limit_buckets') is not null", Boolean.class);
            if (!Boolean.TRUE.equals(tableExists)) {
                throw new IllegalStateException(
                        "Production security rate-limit table is missing; apply Flyway V67 before startup");
            }
            Boolean canUseRateLimitStore = jdbc.queryForObject("""
                    select has_table_privilege(current_user, 'public.api_rate_limit_buckets', 'SELECT')
                       and has_table_privilege(current_user, 'public.api_rate_limit_buckets', 'INSERT')
                       and has_table_privilege(current_user, 'public.api_rate_limit_buckets', 'UPDATE')
                       and has_table_privilege(current_user, 'public.api_rate_limit_buckets', 'DELETE')
                    """, Boolean.class);
            if (!Boolean.TRUE.equals(canUseRateLimitStore)) {
                throw new IllegalStateException(
                        "Production database runtime role requires SELECT, INSERT, UPDATE and DELETE on api_rate_limit_buckets");
            }
        } catch (DataAccessException ex) {
            throw new IllegalStateException(
                    "Unable to verify production security rate-limit table privileges; startup is blocked", ex);
        }
    }

    private boolean isProduction() {
        return "prod".equalsIgnoreCase(appEnvironment)
                || "production".equalsIgnoreCase(appEnvironment)
                || environment.acceptsProfiles(Profiles.of("prod", "production"));
    }
}
