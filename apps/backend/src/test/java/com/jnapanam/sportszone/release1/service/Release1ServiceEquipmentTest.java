package com.jnapanam.sportszone.release1.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.release1.dto.EquipmentRequest;
import com.jnapanam.sportszone.release1.dto.SupportTicketRequest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class Release1ServiceEquipmentTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Release1Service service = new Release1Service(jdbc);

    @Test
    void equipmentIssueRejectsMissingInventoryBeforeWritingTransaction() {
        when(jdbc.queryForList(contains("from equipment_inventory"), any(Object[].class))).thenReturn(List.of());

        assertThrows(IllegalStateException.class, () -> service.issue(UUID.randomUUID(),
                new EquipmentRequest(null, null, UUID.randomUUID(), "Racket", 1, "Good")));

        verify(jdbc, never()).update(contains("equipment_transactions"), any(Object[].class));
    }

    @Test
    void equipmentIssueRejectsQuantityAboveAvailableStock() {
        UUID inventoryId = UUID.randomUUID();
        when(jdbc.queryForList(contains("from equipment_inventory"), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", inventoryId, "available_quantity", 1, "deposit_paise", 5000)));

        assertThrows(IllegalStateException.class, () -> service.issue(UUID.randomUUID(),
                new EquipmentRequest(null, null, UUID.randomUUID(), "Racket", 2, "Good")));

        verify(jdbc, never()).update(contains("equipment_inventory set available_quantity"), any(Object[].class));
        verify(jdbc, never()).update(contains("equipment_transactions"), any(Object[].class));
    }

    @Test
    void equipmentIssueReservesStockAndRecordsDeposit() {
        UUID inventoryId = UUID.randomUUID();
        UUID staff = UUID.randomUUID();
        when(jdbc.queryForList(contains("from equipment_inventory"), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", inventoryId, "available_quantity", 4, "deposit_paise", 2500)));
        when(jdbc.queryForMap(anyString(), any(Object[].class)))
                .thenReturn(Map.of("equipment_name", "Racket", "deposit_paise", 5000L));

        Map<String, Object> result = service.issue(staff,
                new EquipmentRequest(null, null, UUID.randomUUID(), "Racket", 2, "Good"));

        assertEquals("Racket", result.get("equipment_name"));
        verify(jdbc).update(contains("equipment_inventory set available_quantity=available_quantity-?"), eq(2), eq(inventoryId));
        verify(jdbc).update(contains("insert into equipment_transactions"), any(Object[].class));
    }

    @Test
    void returningAlreadyReturnedEquipmentIsIdempotent() {
        UUID transactionId = UUID.randomUUID();
        Map<String, Object> row = new HashMap<>();
        row.put("returned_at", java.time.Instant.parse("2026-12-01T10:00:00Z"));
        row.put("quantity", 1);
        when(jdbc.queryForMap(contains("where id=? for update"), eq(transactionId))).thenReturn(row);

        assertSame(row, service.returnEquipment(UUID.randomUUID(), transactionId, "GOOD", null));

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void damagedEquipmentReturnHoldsDepositAndRestocksInventory() {
        UUID transactionId = UUID.randomUUID();
        UUID inventoryId = UUID.randomUUID();
        Map<String, Object> row = new HashMap<>();
        row.put("returned_at", null);
        row.put("quantity", 2);
        row.put("inventory_id", inventoryId);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(row);

        service.returnEquipment(UUID.randomUUID(), transactionId, "DAMAGED", "Cracked handle");

        verify(jdbc).update(contains("available_quantity=least(total_quantity,available_quantity+?)"), eq(2), eq(inventoryId));
        verify(jdbc).update(contains("deposit_status=?"), any(Object[].class));
    }

    @Test
    void returnWithoutDamageMarksDepositRefundDue() {
        UUID transactionId = UUID.randomUUID();
        Map<String, Object> row = new HashMap<>();
        row.put("returned_at", null);
        row.put("quantity", 1);
        row.put("inventory_id", null);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(row);

        service.returnEquipment(UUID.randomUUID(), transactionId, "GOOD", null);

        verify(jdbc, never()).update(contains("equipment_inventory set available_quantity"), any(Object[].class));
        verify(jdbc).update(contains("deposit_status=?"), any(Object[].class));
    }

    @Test
    void supportTicketDefaultsPriorityAndNormalizesExplicitPriority() {
        UUID user = UUID.randomUUID();
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(Map.of("priority", "NORMAL"));
        service.ticket(user, new SupportTicketRequest("BOOKING", "Booking help", "Need assistance", null));
        verify(jdbc).update(contains("insert into support_tickets"), any(Object[].class));

        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(Map.of("priority", "URGENT"));
        service.ticket(user, new SupportTicketRequest("PAYMENT", "Payment help", "Payment is pending", "urgent"));
        verify(jdbc, times(2)).update(contains("insert into support_tickets"), any(Object[].class));
    }
}
