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
    }

    private boolean isProduction() {
        return "prod".equalsIgnoreCase(appEnvironment)
                || "production".equalsIgnoreCase(appEnvironment)
                || environment.acceptsProfiles(Profiles.of("prod", "production"));
    }
}
