package com.jnapanam.sportszone.commerce;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.commerce.service.CommerceAdminService;
import com.jnapanam.sportszone.commerce.service.CommerceService;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class CommerceAdminServiceOrderStatusTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final CommerceAdminService service = new CommerceAdminService(
            jdbc, mock(CommerceService.class), mock(NotificationService.class));
    private final UUID orderId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void defaultOrder() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(order("PLACED", "PENDING")));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
    }

    @Test
    void rejectsUnsupportedStatusBeforeReadingOrder() {
        assertThatThrownBy(() -> service.orderStatus(actorId, orderId, "REFUNDED"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported order status");
        verifyNoInteractions(jdbc);
    }

    @Test
    void reportsMissingOrder() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        assertThatThrownBy(() -> service.orderStatus(actorId, orderId, "CONFIRMED"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Order not found");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void repeatingCurrentStatusIsIdempotent() {
        service.orderStatus(actorId, orderId, "PLACED");

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsSkippedFulfilmentTransition() {
        assertThatThrownBy(() -> service.orderStatus(actorId, orderId, "PACKED"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Invalid order transition");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void confirmsPlacedOrderWithConditionalStatusUpdate() {
        service.orderStatus(actorId, orderId, " confirmed ");

        verify(jdbc).update(contains("set status=?"), eq("CONFIRMED"), eq(orderId), eq("PLACED"));
    }

    @Test
    void preventsCancellationOfPaidOrder() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(order("CONFIRMED", "PAID")));

        assertThatThrownBy(() -> service.orderStatus(actorId, orderId, "CANCELLED"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already been paid");
        verify(jdbc, never()).update(contains("set status='CANCELLED'"), any(Object[].class));
    }

    private Map<String, Object> order(String status, String paymentStatus) {
        Map<String, Object> row = new HashMap<>();
        row.put("status", status);
        row.put("payment_status", paymentStatus);
        row.put("fulfilment_type", "PICKUP");
        row.put("user_id", null);
        row.put("order_number", "PN-TEST-001");
        row.put("loyalty_points_used", 0L);
        return row;
    }
}
