package com.jnapanam.sportszone.booking.service;

import com.jnapanam.sportszone.booking.dto.HoldRequest;
import com.jnapanam.sportszone.booking.model.*;
import com.jnapanam.sportszone.booking.repository.*;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.time.Instant;
import java.time.LocalTime;
import com.jnapanam.sportszone.catalog.model.Facility;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingServiceTest {
    private final BookingSlotRepository slots=mock(BookingSlotRepository.class);
    private final BookingHoldRepository holds=mock(BookingHoldRepository.class);
    private final BookingRepository bookings=mock(BookingRepository.class);
    private final UserRepository users=mock(UserRepository.class);
    private final NotificationService notifications=mock(NotificationService.class);
    private final BookingService service=new BookingService(slots,holds,bookings,users,notifications,10,15,15);

    @Test void holdAndConfirmRequireTheAddressProofStoreToBeAvailable(){
        UUID user=UUID.randomUUID(),slot=UUID.randomUUID(),hold=UUID.randomUUID();
        assertThrows(IllegalStateException.class,()->service.hold(user,new HoldRequest(slot,1)));
        assertThrows(IllegalStateException.class,()->service.confirm(user,new com.jnapanam.sportszone.booking.dto.ConfirmRequest(hold,PaymentOption.PAY_NOW)));
        verifyNoInteractions(slots,holds,bookings,users,notifications);
    }

    @Test void adminBookingListRejectsReversedDateRangeBeforeRepositoryRead(){
        LocalDate from=LocalDate.of(2026,7,2),to=LocalDate.of(2026,7,1);
        assertThrows(ConflictException.class,()->service.adminList(null,from,to,null,null,null,null,null));
        verifyNoInteractions(bookings);
    }

    @Test void customerAndAdminListsReturnEmptyWhenNoBookingsExist(){
        UUID user=UUID.randomUUID();
        when(bookings.findByUserIdOrderByConfirmedAtDesc(user)).thenReturn(List.of());
        when(bookings.findAllByOrderByConfirmedAtDesc()).thenReturn(List.of());
        assertTrue(service.mine(user).isEmpty());
        assertTrue(service.adminList(LocalDate.of(2026,7,1)).isEmpty());
    }

    @Test void checkInRequiresAnExistingBooking(){
        when(bookings.findByBookingNumberIgnoreCase("missing")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class,()->service.checkIn(UUID.randomUUID(),"missing",null));
    }

    @Test void onlyConfirmedBookingsCanBeCheckedIn(){
        Booking booking=mock(Booking.class);
        when(bookings.findByBookingNumberIgnoreCase("JNZ-1")).thenReturn(Optional.of(booking));
        when(booking.getStatus()).thenReturn(BookingStatus.CANCELLED);
        assertThrows(ConflictException.class,()->service.checkIn(UUID.randomUUID(),"JNZ-1",null));
        verifyNoInteractions(users,notifications);
    }

    @Test void checkInRequiresPaymentAndRejectsDuplicateCheckIn(){
        Booking booking=mock(Booking.class);
        when(bookings.findByBookingNumberIgnoreCase("JNZ-2")).thenReturn(Optional.of(booking));
        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getPaymentStatus()).thenReturn(BookingPaymentStatus.UNPAID);
        assertThrows(ConflictException.class,()->service.checkIn(UUID.randomUUID(),"JNZ-2",null));
        when(booking.getPaymentStatus()).thenReturn(BookingPaymentStatus.PAID);
        when(booking.getCheckedInAt()).thenReturn(Instant.now());
        assertThrows(ConflictException.class,()->service.checkIn(UUID.randomUUID(),"JNZ-2",null));
        verifyNoInteractions(users,notifications);
    }

    @Test void checkOutRequiresCheckInAndRejectsDuplicateCheckout(){
        UUID id=UUID.randomUUID();
        Booking booking=mock(Booking.class);
        when(bookings.findById(id)).thenReturn(Optional.of(booking));
        assertThrows(ConflictException.class,()->service.checkOut(UUID.randomUUID(),id));
        when(booking.getCheckedInAt()).thenReturn(Instant.now());
        when(booking.getCheckedOutAt()).thenReturn(Instant.now());
        assertThrows(ConflictException.class,()->service.checkOut(UUID.randomUUID(),id));
        verifyNoInteractions(users,notifications);
    }

    @Test void undoCheckInRequiresAnExistingCheckedInBooking(){
        UUID id=UUID.randomUUID();
        Booking booking=mock(Booking.class);
        when(bookings.findById(id)).thenReturn(Optional.of(booking));
        assertThrows(ConflictException.class,()->service.undoCheckIn(id));
        UUID missing=UUID.randomUUID();when(bookings.findById(missing)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class,()->service.undoCheckIn(missing));
    }

    @Test void noShowRequiresAConfirmedBookingThatHasNotCheckedIn(){
        UUID id=UUID.randomUUID();
        Booking booking=mock(Booking.class);
        when(bookings.findById(id)).thenReturn(Optional.of(booking));
        when(booking.getStatus()).thenReturn(BookingStatus.PENDING_PAYMENT);
        assertThrows(ConflictException.class,()->service.noShow(id,""));
        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getCheckedInAt()).thenReturn(Instant.now());
        assertThrows(ConflictException.class,()->service.noShow(id,""));
    }

    @Test void releaseRequiresAnActiveHoldOwnedByTheCurrentCustomer(){
        UUID userId=UUID.randomUUID(),holdId=UUID.randomUUID();
        BookingHold hold=mock(BookingHold.class);
        User owner=mock(User.class);
        when(owner.getId()).thenReturn(userId);
        when(hold.getUser()).thenReturn(owner);
        when(hold.getStatus()).thenReturn(HoldStatus.RELEASED);
        when(holds.findLocked(holdId)).thenReturn(Optional.of(hold));
        assertThrows(ConflictException.class,()->service.release(userId,holdId));
        verifyNoInteractions(slots);
    }

    @Test void cancellationAndCheckoutReportMissingBookings(){
        UUID id=UUID.randomUUID();
        when(bookings.findById(id)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class,()->service.cancel(UUID.randomUUID(),id));
        assertThrows(NotFoundException.class,()->service.checkOut(UUID.randomUUID(),id));
    }

    @Test void cleanupJobsReturnZeroWhenNoExpiredRecordsExist(){
        when(bookings.findByStatusAndPaymentExpiresAtLessThanEqual(eq(BookingStatus.PENDING_PAYMENT),any(Instant.class))).thenReturn(List.of());
        when(holds.findByStatusAndExpiresAtLessThanEqual(eq(HoldStatus.ACTIVE),any(Instant.class))).thenReturn(List.of());
        assertEquals(0,service.cleanupUnpaid());
        assertDoesNotThrow(service::cleanupExpired);
    }

    @Test void cleanupUnpaidExpiresPaymentAndReleasesConfirmedSlotCapacity() {
        User customer=mock(User.class);
        BookingSlot slot=new BookingSlot(mock(Facility.class),LocalDate.now().plusDays(2),
            LocalTime.of(10,0),LocalTime.of(11,0),10);
        slot.confirm(2);
        Booking booking=new Booking(customer,slot,2,true,PaymentOption.PAY_NOW,true,Instant.now().minusSeconds(30));
        when(bookings.findByStatusAndPaymentExpiresAtLessThanEqual(eq(BookingStatus.PENDING_PAYMENT),any(Instant.class)))
            .thenReturn(List.of(booking));
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));

        assertEquals(1,service.cleanupUnpaid());

        assertEquals(BookingStatus.PAYMENT_EXPIRED,booking.getStatus());
        assertEquals(0,slot.getBookedCount());
        assertEquals(BookingPaymentStatus.UNPAID,booking.getPaymentStatus());
    }

    @Test void cleanupExpiredReleasesCapacityAndMarksActiveHoldExpired() {
        User customer=mock(User.class);
        BookingSlot slot=new BookingSlot(mock(Facility.class),LocalDate.now().plusDays(2),
            LocalTime.of(10,0),LocalTime.of(11,0),10);
        slot.hold(3);
        BookingHold hold=new BookingHold(customer,slot,3,Instant.now().minusSeconds(30));
        when(holds.findByStatusAndExpiresAtLessThanEqual(eq(HoldStatus.ACTIVE),any(Instant.class)))
            .thenReturn(List.of(hold));
        when(holds.findLocked(hold.getId())).thenReturn(Optional.of(hold));
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));

        service.cleanupExpired();

        assertEquals(HoldStatus.EXPIRED,hold.getStatus());
        assertEquals(0,slot.getHeldCount());
    }

    @Test void cleanupExpiredDoesNotReleaseCapacityWhenHoldWasAlreadyChangedConcurrently() {
        BookingHold candidate=mock(BookingHold.class),reloaded=mock(BookingHold.class);
        UUID holdId=UUID.randomUUID();
        when(candidate.getId()).thenReturn(holdId);
        when(holds.findByStatusAndExpiresAtLessThanEqual(eq(HoldStatus.ACTIVE),any(Instant.class)))
            .thenReturn(List.of(candidate));
        when(holds.findLocked(holdId)).thenReturn(Optional.of(reloaded));
        when(reloaded.getStatus()).thenReturn(HoldStatus.RELEASED);

        service.cleanupExpired();

        verifyNoInteractions(slots);
        verify(reloaded,never()).change(HoldStatus.EXPIRED);
    }
}
