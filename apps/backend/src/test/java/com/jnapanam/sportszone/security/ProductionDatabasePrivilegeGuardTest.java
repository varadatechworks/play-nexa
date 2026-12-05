package com.jnapanam.sportszone.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class ProductionDatabasePrivilegeGuardTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    private ProductionDatabasePrivilegeGuard productionGuard() {
        return new ProductionDatabasePrivilegeGuard(jdbc,
                new MockEnvironment().withProperty("APP_ENV", "production"), "production");
    }

    @Test
    void nonProductionDoesNotQueryDatabaseRolePrivileges() throws Exception {
        var environment = new MockEnvironment().withProperty("APP_ENV", "development");
        new ProductionDatabasePrivilegeGuard(jdbc, environment, "development")
                .run(new DefaultApplicationArguments(new String[0]));
        verifyNoInteractions(jdbc);
    }

    @Test
    void acceptsNonSuperuserRoleWithoutBypassRls() throws Exception {
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of("rolsuper", false, "rolbypassrls", false));
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true, true);

        assertDoesNotThrow(() -> productionGuard().run(new DefaultApplicationArguments(new String[0])));

        verify(jdbc).queryForMap(contains("rolbypassrls"));
        verify(jdbc, times(2)).queryForObject(anyString(), eq(Boolean.class));
    }

    @Test
    void rejectsSuperuserRuntimeRole() {
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of("rolsuper", true, "rolbypassrls", false));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> productionGuard().run(new DefaultApplicationArguments(new String[0])));

        assertTrue(failure.getMessage().contains("non-superuser"));
    }

    @Test
    void rejectsBypassRlsRuntimeRole() {
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of("rolsuper", false, "rolbypassrls", true));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> productionGuard().run(new DefaultApplicationArguments(new String[0])));

        assertTrue(failure.getMessage().contains("BYPASSRLS"));
    }

    @Test
    void failsClosedWhenDatabaseRolePrivilegesCannotBeVerified() {
        when(jdbc.queryForMap(anyString())).thenThrow(new DataAccessResourceFailureException("database unavailable"));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> productionGuard().run(new DefaultApplicationArguments(new String[0])));

        assertTrue(failure.getMessage().contains("Unable to verify"));
        assertNotNull(failure.getCause());
    }

    @Test
    void rejectsProductionStartupWhenRateLimitMigrationIsMissing() {
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of("rolsuper", false, "rolbypassrls", false));
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(false);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> productionGuard().run(new DefaultApplicationArguments(new String[0])));

        assertTrue(failure.getMessage().contains("rate-limit table is missing"));
        verify(jdbc, never()).queryForObject(contains("has_table_privilege"), eq(Boolean.class));
    }

    @Test
    void rejectsProductionStartupWhenRuntimeRoleCannotUseRateLimitTable() {
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of("rolsuper", false, "rolbypassrls", false));
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true, false);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> productionGuard().run(new DefaultApplicationArguments(new String[0])));

        assertTrue(failure.getMessage().contains("requires SELECT, INSERT, UPDATE and DELETE"));
    }
}
