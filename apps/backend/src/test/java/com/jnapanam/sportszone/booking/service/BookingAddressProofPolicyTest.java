package com.jnapanam.sportszone.booking.service;

import com.jnapanam.sportszone.booking.dto.HoldRequest;
import com.jnapanam.sportszone.booking.model.*;
import com.jnapanam.sportszone.booking.repository.*;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingAddressProofPolicyTest {
    private BookingService service() {
        return new BookingService(mock(BookingSlotRepository.class), mock(BookingHoldRepository.class),
                mock(BookingRepository.class), mock(UserRepository.class), mock(NotificationService.class), 10, 15, 15);
    }

    @Test
    void latestRejectedAddressProofBlocksNewBookingBeforeAnyBookingMutation() {
        BookingSlotRepository slots = mock(BookingSlotRepository.class);
        BookingHoldRepository holds = mock(BookingHoldRepository.class);
        UserRepository users = mock(UserRepository.class);
        BookingService service = new BookingService(slots, holds, mock(BookingRepository.class), users,
                mock(NotificationService.class), 10, 15, 15);
        JdbcTemplate identity = mock(JdbcTemplate.class);
        service.identityDocumentDb(identity);
        UUID userId = UUID.randomUUID();
        when(identity.query(anyString(), any(RowMapper.class), eq(userId))).thenReturn(List.of("REJECTED"));

        ConflictException error = assertThrows(ConflictException.class,
                () -> service.hold(userId, new HoldRequest(UUID.randomUUID(), 1)));

        assertTrue(error.getMessage().contains("Address proof was rejected"));
        verify(identity).query(contains("order by uploaded_at desc limit 1"), any(RowMapper.class), eq(userId));
        verifyNoInteractions(slots, holds, users);
    }

    @Test
    void missingLatestAddressProofUsesRequiredProofMessageAndFailsClosed() {
        BookingService service = service();
        JdbcTemplate identity = mock(JdbcTemplate.class);
        service.identityDocumentDb(identity);
        UUID userId = UUID.randomUUID();
        when(identity.query(anyString(), any(RowMapper.class), eq(userId))).thenReturn(List.of());

        ConflictException error = assertThrows(ConflictException.class,
                () -> service.hold(userId, new HoldRequest(UUID.randomUUID(), 1)));

        assertTrue(error.getMessage().contains("Address proof is required"));
    }

    @Test
    void onlyPendingOrApprovedAddressProofCanProceed() {
        assertAll(
                () -> assertTrue(BookingService.bookingProofAllowsBooking("PENDING")),
                () -> assertTrue(BookingService.bookingProofAllowsBooking("APPROVED")),
                () -> assertFalse(BookingService.bookingProofAllowsBooking("REJECTED")),
                () -> assertFalse(BookingService.bookingProofAllowsBooking("NOT_SUBMITTED")),
                () -> assertFalse(BookingService.bookingProofAllowsBooking(null))
        );
    }

    @Test
    void rejectionAndMissingProofMessagesRemainDistinctAndActionable() {
        assertTrue(BookingService.bookingProofMessage("REJECTED").contains("Upload a corrected"));
        assertTrue(BookingService.bookingProofMessage("NOT_SUBMITTED").contains("Address proof is required"));
        assertTrue(BookingService.bookingProofMessage(null).contains("Address proof is required"));
    }
}
