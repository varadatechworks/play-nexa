package com.jnapanam.sportszone.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jnapanam.sportszone.booking.repository.BookingRepository;
import com.jnapanam.sportszone.booking.service.BookingService;
import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.loyalty.service.LoyaltyService;
import com.jnapanam.sportszone.membership.repository.CustomerMembershipRepository;
import com.jnapanam.sportszone.notification.service.NotificationService;
import com.jnapanam.sportszone.payment.config.PaymentProperties;
import com.jnapanam.sportszone.payment.dto.RefundRequest;
import com.jnapanam.sportszone.payment.gateway.PaymentGateway;
import com.jnapanam.sportszone.payment.model.*;
import com.jnapanam.sportszone.payment.repository.*;
import com.jnapanam.sportszone.promotion.service.PromotionService;
import com.jnapanam.sportszone.tournament.repository.TournamentTeamRepository;
import com.jnapanam.sportszone.training.repository.TrainingEnrollmentRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RazorpayWebhookLifecycleTest {
    final PaymentOrderRepository orders = mock(PaymentOrderRepository.class);
    final PaymentRefundRepository refunds = mock(PaymentRefundRepository.class);
    final PaymentWebhookEventRepository events = mock(PaymentWebhookEventRepository.class);
    final PaymentGateway gateway = mock(PaymentGateway.class);
    final NotificationService notifications = mock(NotificationService.class);
    final BookingRepository bookings = mock(BookingRepository.class);
    final PaymentService service = new PaymentService(orders, refunds,
            mock(UserRepository.class), bookings, mock(CustomerMembershipRepository.class),
            mock(TrainingEnrollmentRepository.class), gateway,
            new PaymentProperties("razorpay","rzp_test_dummy","testsecret","webhooksecret","INR"),
            events, notifications, mock(TournamentTeamRepository.class), mock(BookingService.class),
            mock(PromotionService.class), mock(LoyaltyService.class));
    final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach void acceptedSignatures() {
        when(gateway.verifyWebhook(anyString(), anyString())).thenReturn(true);
        when(gateway.provider()).thenReturn("RAZORPAY");
    }

    void event(String id, String json) throws Exception {
        service.webhook(id,"valid-signature",json,mapper.readTree(json));
    }

    @Test void invalidSignatureRejectedBeforeDuplicateLookup() throws Exception {
        when(gateway.verifyWebhook(anyString(), anyString())).thenReturn(false);
        assertThrows(BadRequestException.class,
            () -> event("evt-fake", "{\"event\":\"payment.failed\"}"));
        verifyNoInteractions(events);
    }

    @Test void duplicateVerifiedEventIgnored() throws Exception {
        when(events.existsByProviderEventId("evt-duplicate")).thenReturn(true);
        event("evt-duplicate","{\"event\":\"payment.failed\"}");
        verify(events,never()).save(any());
    }

    @Test void failedAttemptIsRecordedWithoutCancellingOrder() throws Exception {
        event("evt-failed","{\"event\":\"payment.failed\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_failed_1\",\"order_id\":\"order_1\",\"amount\":10000}}}}");
        ArgumentCaptor<PaymentWebhookEvent> captor = ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(captor.capture());
        assertEquals("payment.failed",captor.getValue().getEventType());
        assertEquals("OBSERVED",captor.getValue().getStatus());
        assertEquals("order_1",captor.getValue().getProviderOrderId());
        verifyNoInteractions(orders);
        verifyNoInteractions(notifications);
    }

    @Test void capturedSubscriptionPaymentWithoutOrderIsAuditedNotRejected() throws Exception {
        event("evt-sub-captured",
                "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_subscription_1\",\"order_id\":null,\"invoice_id\":\"inv_123\",\"amount\":15000,\"status\":\"captured\"}}}}");
        ArgumentCaptor<PaymentWebhookEvent> captured = ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(captured.capture());
        assertEquals("UNMATCHED", captured.getValue().getStatus());
        assertEquals("pay_subscription_1", captured.getValue().getProviderPaymentId());
        verifyNoInteractions(orders);
        verifyNoInteractions(notifications);
    }

    @Test
    void settlementEventIsAuditedButNeverFulfilsBooking() throws Exception {
        event("evt-settlement","{\"event\":\"settlement.processed\",\"payload\":{\"settlement\":{\"entity\":{\"id\":\"setl_001\",\"amount\":50000}}}}");
        ArgumentCaptor<PaymentWebhookEvent> captor = ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(captor.capture());
        assertEquals("settlement.processed",captor.getValue().getEventType());
        assertEquals("setl_001",captor.getValue().getProviderObjectId());
        assertEquals("OBSERVED",captor.getValue().getStatus());
        verifyNoInteractions(orders);
    }

    PaymentOrder paidOrder(){
        User user=mock(User.class);
        when(user.getId()).thenReturn(UUID.randomUUID());
        PaymentOrder order=new PaymentOrder(user,PaymentPurpose.MEMBERSHIP,UUID.randomUUID(),10000,"INR","RAZORPAY","key");
        order.providerOrder("order_001");
        order.paid("pay_001");
        return order;
    }

    @Test void razorpayRefundCreationRemainsRequestedUntilWebhook() {
        PaymentOrder order=paidOrder();
        when(orders.findLockedById(order.getId())).thenReturn(Optional.of(order));
        when(refunds.findByPaymentOrderId(order.getId())).thenReturn(List.of());
        when(refunds.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.refund(eq("pay_001"),eq(10000L),anyString(),anyString()))
            .thenReturn(new PaymentGateway.Refund("rfnd_001"));
        var result=service.refund(order.getId(),new RefundRequest(null,"Customer request"));
        assertEquals(RefundStatus.REQUESTED,result.status());
        assertEquals("rfnd_001",result.providerRefundId());
        assertEquals(PaymentStatus.PAID,order.getStatus());
        verifyNoInteractions(notifications);
    }

    @Test void verifiedRefundProcessedMarksPaymentRefundedOnce() throws Exception {
        PaymentOrder order=paidOrder();
        PaymentRefund refund=new PaymentRefund(order,10000,"Customer request");
        refund.submitted("rfnd_001");
        when(refunds.findByProviderRefundId("rfnd_001")).thenReturn(Optional.of(refund));
        when(refunds.findByPaymentOrderId(order.getId())).thenReturn(List.of(refund));
        String json = """
                {"event":"refund.processed","payload":{"refund":{"entity":{"id":"rfnd_001","payment_id":"pay_001","amount":10000}}}}
                """;
        event("evt-refund-processed",json);
        assertEquals(RefundStatus.PROCESSED,refund.getStatus());
        assertEquals(PaymentStatus.REFUNDED,order.getStatus());
        verify(notifications).refund(eq(order.getUser().getId()),eq(order.getReceiptNumber()),eq(10000L));
        event("evt-refund-second-event",json);
        verify(notifications,times(1)).refund(any(),anyString(),anyLong());
    }

    @Test void processedRefundAndRetainedDeductionSettleTheRemainingCapturedBalance() throws Exception {
        PaymentOrder order=paidOrder();
        order.refundStatus(5000L);
        PaymentRefund earlier=new PaymentRefund(order,5000L,"Earlier approved partial refund");
        earlier.submitted("rfnd_previous");
        earlier.processed("rfnd_previous");
        PaymentRefund next=new PaymentRefund(order,8000L,"Cancellation with retained venue fee",2000L,
                "Venue administration charge");
        next.submitted("rfnd_deduction");
        when(orders.findLockedById(order.getId())).thenReturn(Optional.of(order));
        when(refunds.findByProviderRefundId("rfnd_deduction")).thenReturn(Optional.of(next));
        when(refunds.findByPaymentOrderId(order.getId())).thenReturn(List.of(earlier,next));
        String json = """
                {"event":"refund.processed","payload":{"refund":{"entity":{"id":"rfnd_deduction","payment_id":"pay_001","amount":8000}}}}
                """;
        event("evt-refund-with-deduction",json);
        assertEquals(RefundStatus.PROCESSED,next.getStatus());
        assertEquals(PaymentStatus.REFUNDED,order.getStatus(),
                "the prior 5,000 refund plus 8,000 refund and 2,000 retained charge settle 15,000");
        assertThrows(ConflictException.class,
                ()->service.refund(order.getId(),new RefundRequest(null,"Do not refund retained fee")));
        verify(notifications).refund(eq(order.getUser().getId()),eq(order.getReceiptNumber()),eq(8000L));
    }

    @Test void failedRefundDoesNotMakePaymentRefunded() throws Exception {
        PaymentOrder order=paidOrder();
        PaymentRefund refund=new PaymentRefund(order,10000,"Request");
        refund.submitted("rfnd_001");
        when(refunds.findByProviderRefundId("rfnd_001")).thenReturn(Optional.of(refund));
        event("evt-refund-failed","{\"event\":\"refund.failed\",\"payload\":{\"refund\":{\"entity\":{\"id\":\"rfnd_001\",\"payment_id\":\"pay_001\",\"amount\":10000}}}}");
        assertEquals(RefundStatus.FAILED,refund.getStatus());
        assertEquals(PaymentStatus.PAID,order.getStatus());
        verifyNoInteractions(notifications);
    }

    @Test void mismatchedRefundPaymentIdRejected() throws Exception {
        PaymentOrder order=paidOrder();
        PaymentRefund refund=new PaymentRefund(order,10000,"Request");
        refund.submitted("rfnd_001");
        when(refunds.findByProviderRefundId("rfnd_001")).thenReturn(Optional.of(refund));
        assertThrows(BadRequestException.class,()->event("evt-mismatch","{\"event\":\"refund.processed\",\"payload\":{\"refund\":{\"entity\":{\"id\":\"rfnd_001\",\"payment_id\":\"pay_OTHER\",\"amount\":10000}}}}"));
        assertEquals(RefundStatus.REQUESTED,refund.getStatus());
        verify(events,never()).save(any());
    }
    @Test void secondDistinctCapturedPaymentForPaidOrderRequiresReconciliation() throws Exception {
        PaymentOrder order=paidOrder();
        when(orders.findByProviderOrderId("order_001")).thenReturn(Optional.of(order));
        event("evt-second-capture",
          "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_002\",\"order_id\":\"order_001\",\"amount\":10000,\"currency\":\"INR\",\"status\":\"captured\"}}}}");
        assertEquals("pay_001",order.getProviderPaymentId(),"the original payment remains linked to the order");
        ArgumentCaptor<PaymentWebhookEvent> captured=ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(captured.capture());
        assertEquals("REVIEW_REQUIRED",captured.getValue().getStatus());
        assertEquals("pay_002",captured.getValue().getProviderPaymentId());
        verifyNoInteractions(notifications);
    }

    @Test void duplicateCapturedEventForSamePaymentIsAuditedWithoutSecondFulfilment() throws Exception {
        PaymentOrder order=paidOrder();
        when(orders.findByProviderOrderId("order_001")).thenReturn(Optional.of(order));
        event("evt-same-capture-new-event-id",
          "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_001\",\"order_id\":\"order_001\",\"amount\":10000,\"currency\":\"INR\",\"status\":\"captured\"}}}}");
        ArgumentCaptor<PaymentWebhookEvent> captured=ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(captured.capture());
        assertEquals("ALREADY_APPLIED",captured.getValue().getStatus());
        verifyNoInteractions(notifications);
    }

    @Test void lateCapturedPaymentAfterBookingExpiryMustBeRecordedForReconciliation() throws Exception {
        User user=mock(User.class);
        when(user.getId()).thenReturn(UUID.randomUUID());
        UUID bookingId=UUID.randomUUID();
        PaymentOrder order=new PaymentOrder(user,PaymentPurpose.BOOKING,bookingId,15000L,
            "INR","RAZORPAY","late-123");
        order.providerOrder("order_late_123");
        com.jnapanam.sportszone.booking.model.Booking booking =
            mock(com.jnapanam.sportszone.booking.model.Booking.class);
        when(booking.getStatus()).thenReturn(
            com.jnapanam.sportszone.booking.model.BookingStatus.PAYMENT_EXPIRED);
        when(bookings.findById(bookingId)).thenReturn(Optional.of(booking));
        when(orders.findByProviderOrderId("order_late_123")).thenReturn(Optional.of(order));
        event("evt-late-captured",
          "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_late_123\",\"order_id\":\"order_late_123\",\"amount\":15000,\"currency\":\"INR\",\"status\":\"captured\"}}}}");
        assertEquals(PaymentStatus.PAID,order.getStatus());
        assertEquals("pay_late_123",order.getProviderPaymentId());
        verify(booking,never()).paid();
        verifyNoInteractions(notifications);
        ArgumentCaptor<PaymentWebhookEvent> eventsCaptor=ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(eventsCaptor.capture());
        assertEquals("REVIEW_REQUIRED",eventsCaptor.getValue().getStatus());
        assertEquals("order_late_123",eventsCaptor.getValue().getProviderOrderId());
    }

    @Test void invalidWebhookEnvelopeIsRejectedBeforeAnyEventIsPersisted() throws Exception {
        assertThrows(BadRequestException.class,
            ()->event(" ", "{\"event\":\"payment.failed\"}"));
        assertThrows(BadRequestException.class,
            ()->event("E".repeat(161), "{\"event\":\"payment.failed\"}"));
        assertThrows(BadRequestException.class,
            ()->event("evt-no-type", "{\"payload\":{}}"));
        assertThrows(BadRequestException.class,
            ()->event("evt-long-type", "{\"event\":\""+"x".repeat(81)+"\"}"));
        verify(events,never()).save(any());
    }

    @Test void capturedEventWithoutPaymentIdIsRejected() throws Exception {
        assertThrows(BadRequestException.class,
            ()->event("evt-no-payment-id",
                "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"order_id\":\"order_1\",\"amount\":10000,\"currency\":\"INR\"}}}}"));
        verify(events,never()).save(any());
        verifyNoInteractions(notifications);
    }

    @Test void capturedEventWithUnknownOrderIsAuditedAsUnmatched() throws Exception {
        when(orders.findByProviderOrderId("order_unknown")).thenReturn(Optional.empty());
        event("evt-unknown-order",
            "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_unknown_1\",\"order_id\":\"order_unknown\",\"amount\":10000,\"currency\":\"INR\",\"status\":\"captured\"}}}}");
        ArgumentCaptor<PaymentWebhookEvent> captured=ArgumentCaptor.forClass(PaymentWebhookEvent.class);
        verify(events).save(captured.capture());
        assertEquals("UNMATCHED",captured.getValue().getStatus());
        assertEquals("pay_unknown_1",captured.getValue().getProviderPaymentId());
        verifyNoInteractions(notifications);
    }
}
