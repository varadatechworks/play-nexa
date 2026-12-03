package com.jnapanam.sportszone.release1.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdvancedLifecycleServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AdvancedLifecycleService service = new AdvancedLifecycleService(jdbc);

    @Test void freezeMembershipUpdatesExpiryAndWritesLifecycleEvent() {
        UUID actor=UUID.randomUUID(), membership=UUID.randomUUID();
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("action","FREEZE"));
        assertEquals("FREEZE",service.membership(actor,membership,"freeze","Customer request").get("action"));
        verify(jdbc).update(contains("frozen_until=current_date+interval '30 day'"),eq(membership));
        verify(jdbc).update(contains("membership_lifecycle_events"),any(Object[].class));
    }

    @Test void resumeMembershipClearsFreezeAndWritesEvent() {
        UUID actor=UUID.randomUUID(), membership=UUID.randomUUID();
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("action","RESUME"));
        service.membership(actor,membership,"resume",null);
        verify(jdbc).update(contains("set frozen_until=null"),eq(membership));
        verify(jdbc).update(contains("membership_lifecycle_events"),any(Object[].class));
    }

    @Test void extendMembershipAddsThirtyDaysAndWritesEvent() {
        UUID actor=UUID.randomUUID(), membership=UUID.randomUUID();
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("action","EXTEND"));
        service.membership(actor,membership,"extend","Service recovery");
        verify(jdbc).update(contains("end_date=end_date+30"),eq(membership));
        verify(jdbc).update(contains("membership_lifecycle_events"),any(Object[].class));
    }

    @Test void unknownMembershipActionDoesNotMutateMembershipButIsAudited() {
        UUID actor=UUID.randomUUID(), membership=UUID.randomUUID();
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("action","NOTE"));
        service.membership(actor,membership,"note","Reviewed");
        verify(jdbc,never()).update(contains("customer_memberships"),any(Object[].class));
        verify(jdbc).update(contains("membership_lifecycle_events"),any(Object[].class));
    }

    @Test void waitlistUsesNextPositionForBatch() {
        UUID user=UUID.randomUUID(), batch=UUID.randomUUID();
        when(jdbc.queryForObject(contains("max(position)"),eq(Integer.class),eq(batch))).thenReturn(4);
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("position",5));
        assertEquals(5,service.waitlist(user,batch,"Participant").get("position"));
        verify(jdbc).update(contains("insert into training_waitlist"),any(Object[].class));
    }

    @Test void certificateInsertIsIdempotentAndReturnsEnrollmentCertificate() {
        UUID enrollment=UUID.randomUUID();
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("enrollment_id",enrollment));
        assertEquals(enrollment,service.certificate(enrollment).get("enrollment_id"));
        verify(jdbc).update(contains("on conflict(enrollment_id) do nothing"),any(Object[].class));
        verify(jdbc).queryForMap(contains("where enrollment_id=?"),eq(enrollment));
    }

    @Test void resultApprovalPersistsApproverAndApprovalTimestamp() {
        UUID actor=UUID.randomUUID(), result=UUID.randomUUID();
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("status","APPROVED"));
        assertEquals("APPROVED",service.approveResult(actor,result).get("status"));
        verify(jdbc).update(contains("status='APPROVED'"),eq(actor),eq(result));
    }

    @Test void reportsExposeOperationalMetricsFromSingleAggregateQuery() {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("metric","OPEN_SUPPORT","value",2)));
        assertEquals(2,service.reports().getFirst().get("value"));
        verify(jdbc).queryForList(contains("PENDING_REMINDERS"));
    }

    @Test void membershipHistoryIsScopedToRequestedMembership() {
        UUID membership=UUID.randomUUID();
        when(jdbc.queryForList(contains("where membership_id=?"),eq(membership))).thenReturn(List.of());
        assertTrue(service.membershipHistory(membership).isEmpty());
        verify(jdbc).queryForList(contains("where membership_id=?"),eq(membership));
    }

    @Test void reminderSchedulePersistsRequestedInstantAndReference() {
        UUID user=UUID.randomUUID(), reference=UUID.randomUUID();
        Instant scheduledAt=Instant.parse("2026-12-10T09:30:00Z");
        when(jdbc.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("scheduled_at",scheduledAt));
        assertEquals(scheduledAt,service.schedule(user,"BOOKING","BOOKING",reference,scheduledAt).get("scheduled_at"));
        verify(jdbc).update(contains("insert into reminder_schedule"),any(Object[].class));
    }
}
