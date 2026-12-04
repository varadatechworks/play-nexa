package com.jnapanam.sportszone.tenancy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class TenantDomainResolverNormalizationTest {
    @Test void rejectsMissingLocalNumericAndUrlLikeHostnames() {
        assertNull(TenantDomainResolver.normalizeHostname(null));
        assertNull(TenantDomainResolver.normalizeHostname("  "));
        assertNull(TenantDomainResolver.normalizeHostname("localhost"));
        assertNull(TenantDomainResolver.normalizeHostname("127.0.0.1"));
        assertNull(TenantDomainResolver.normalizeHostname("https://arena.example.test"));
        assertNull(TenantDomainResolver.normalizeHostname("arena.example.test/path"));
        assertNull(TenantDomainResolver.normalizeHostname("user@arena.example.test"));
        assertNull(TenantDomainResolver.normalizeHostname("[2001:db8::1]"));
    }

    @Test void rejectsMalformedPortsAndMultipleColonSeparators() {
        assertNull(TenantDomainResolver.normalizeHostname("arena.example.test:bad"));
        assertNull(TenantDomainResolver.normalizeHostname("arena.example.test:0"));
        assertNull(TenantDomainResolver.normalizeHostname("arena.example.test:65536"));
        assertNull(TenantDomainResolver.normalizeHostname("arena.example.test:443:80"));
    }

    @Test void canonicalizesInternationalizedNamesCaseAndDefaultDnsDot() {
        assertEquals("xn--mnich-kva.example",TenantDomainResolver.normalizeHostname("MÜNICH.EXAMPLE."));
        assertEquals("arena.example.test",TenantDomainResolver.normalizeHostname(" Arena.Example.Test.:443 "));
    }

    @Test void rejectsInvalidIdnLabelsAndOverlongHostnames() {
        assertNull(TenantDomainResolver.normalizeHostname("bad_label.example.test"));
        assertNull(TenantDomainResolver.normalizeHostname("a".repeat(254)));
    }

    @Test void databaseHostingModeAcceptsOnlyDedicatedDeploymentAliases() {
        assertNull(TenantDomainResolver.databaseHostingMode(null));
        assertEquals("CUSTOMER_HOSTED",TenantDomainResolver.databaseHostingMode(" customer-hosted "));
        assertEquals("PLAYNEXA_MANAGED_SINGLE_TENANT",
            TenantDomainResolver.databaseHostingMode("playnexa-managed-single-tenant"));
        assertEquals("PLAYNEXA_MANAGED_SINGLE_TENANT",TenantDomainResolver.databaseHostingMode("dedicated"));
        assertNull(TenantDomainResolver.databaseHostingMode("multi-tenant-saas"));
        assertNull(TenantDomainResolver.databaseHostingMode("unknown"));
    }
}
