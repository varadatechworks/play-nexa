package com.jnapanam.sportszone.booking.service;

import com.jnapanam.sportszone.booking.model.*;
import com.jnapanam.sportszone.booking.repository.*;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingAdminListFilterTest {
    private final BookingRepository bookings = mock(BookingRepository.class);
    private final Booking booking = mock(Booking.class);
    private final BookingSlot slot = mock(BookingSlot.class);
    private final Facility facility = mock(Facility.class);
    private final Sport sport = mock(Sport.class);
    private final User customer = mock(User.class);
    private final UUID facilityId = UUID.randomUUID();
    private final LocalDate slotDate = LocalDate.of(2026, 11, 12);
    private final BookingService service = new BookingService(mock(BookingSlotRepository.class),
            mock(BookingHoldRepository.class), bookings, mock(UserRepository.class),
            mock(NotificationService.class), 10, 15, 15);

    @BeforeEach
    void setUp() {
        when(bookings.findAllByOrderByConfirmedAtDesc()).thenReturn(List.of(booking));
        when(booking.getSlot()).thenReturn(slot);
        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getPaymentStatus()).thenReturn(BookingPaymentStatus.UNPAID);
        when(booking.getBookingNumber()).thenReturn("PNX-100");
        when(booking.getUser()).thenReturn(customer);
        when(customer.getFullName()).thenReturn("Prasanna Customer");
        when(customer.getEmail()).thenReturn("customer@example.test");
        when(customer.getMobile()).thenReturn("9999999999");
        when(slot.getDate()).thenReturn(slotDate);
        when(slot.getFacility()).thenReturn(facility);
        when(facility.getId()).thenReturn(facilityId);
        when(facility.getName()).thenReturn("Central Arena");
        when(facility.getSport()).thenReturn(sport);
        when(sport.getName()).thenReturn("Badminton");
        when(sport.getCode()).thenReturn("BADMINTON");
    }

    @Test
    void dateFiltersExcludeBookingsOutsideTheRequestedRange() {
        assertTrue(service.adminList(null, slotDate.plusDays(1), null, null, null, null, null, null).isEmpty());
        assertTrue(service.adminList(null, null, slotDate.minusDays(1), null, null, null, null, null).isEmpty());
    }

    @Test
    void sportFilterMatchesNameOrCodeAndExcludesUnrelatedSports() {
        assertTrue(service.adminList(null, null, null, "TENNIS", null, null, null, null).isEmpty());
    }

    @Test
    void facilityFilterExcludesBookingsFromOtherFacilities() {
        assertTrue(service.adminList(null, null, null, "BADMINTON", UUID.randomUUID(), null, null, null).isEmpty());
    }

    @Test
    void statusAndPaymentFiltersExcludeNonMatchingBookings() {
        assertTrue(service.adminList(null, null, null, null, null, "CANCELLED", null, null).isEmpty());
        assertTrue(service.adminList(null, null, null, null, null, null, "PAID", null).isEmpty());
    }

    @Test
    void freeTextFilterDoesNotReturnUnrelatedCustomersOrFacilities() {
        assertTrue(service.adminList(null, null, null, null, null, null, null, "not-a-customer-or-arena").isEmpty());
    }

    @Test
    void matchingDateAndSportFiltersKeepTheBookingForResponseMapping() {
        when(booking.getId()).thenReturn(UUID.randomUUID());
        assertEquals(1, service.adminList(null, slotDate, slotDate, "badminton", facilityId,
                "confirmed", "unpaid", "customer@example.test").size());
    }
}
