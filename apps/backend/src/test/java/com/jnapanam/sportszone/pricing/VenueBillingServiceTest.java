package com.jnapanam.sportszone.pricing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jnapanam.sportszone.booking.model.Booking;
import com.jnapanam.sportszone.booking.repository.BookingRepository;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.payment.model.*;
import com.jnapanam.sportszone.payment.repository.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VenueBillingServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final PaymentOrderRepository orders=mock(PaymentOrderRepository.class);
    private final BookingRepository bookings=mock(BookingRepository.class);
    private final PaymentRefundRepository refunds=mock(PaymentRefundRepository.class);
    private final VenueBillingService service=new VenueBillingService(jdbc,orders,bookings,refunds,new ObjectMapper());

    @Test void merchantDraftCanBeSavedWithoutGstin(){
        var draft=new VenueBillingService.BillingProfile("Jnapanam Sports Zone",null,
           "", "29",null,null);
        assertDoesNotThrow(()->service.updateProfile(draft));
        verify(jdbc).update(contains("insert into venue_billing_profile"),any(Object[].class));
    }

    @Test void anotherCustomerCannotReadReceiptOrRequestInvoice(){
        UUID paymentId=UUID.randomUUID(),ownerId=UUID.randomUUID(),attackerId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        com.jnapanam.sportszone.identity.model.User owner=mock(com.jnapanam.sportszone.identity.model.User.class);
        when(owner.getId()).thenReturn(ownerId);
        when(order.getUser()).thenReturn(owner);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        assertThrows(com.jnapanam.sportszone.common.exception.NotFoundException.class,
            ()->service.receipt(attackerId,paymentId,false));
        assertThrows(com.jnapanam.sportszone.common.exception.NotFoundException.class,
            ()->service.requestOwnInvoice(attackerId,paymentId));
    }

    @Test void invoiceCannotBeIssuedBeforeCapture(){
        UUID id=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getStatus()).thenReturn(PaymentStatus.CREATED);
        when(orders.findById(id)).thenReturn(Optional.of(order));
        assertThrows(ConflictException.class,()->service.issueInvoice(id,
            new VenueBillingService.InvoiceDetails(null,"29","Arena Bengaluru","CGST_SGST")));
        verifyNoInteractions(bookings);
    }

    @Test void invoiceCannotBeIssuedForBookingWithoutTaxSnapshot(){
        UUID id=UUID.randomUUID(),reference=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);Booking booking=mock(Booking.class);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getPurpose()).thenReturn(PaymentPurpose.BOOKING);
        when(order.getReferenceId()).thenReturn(reference);
        when(orders.findById(id)).thenReturn(Optional.of(order));
        when(bookings.findById(reference)).thenReturn(Optional.of(booking));
        assertThrows(ConflictException.class,()->service.issueInvoice(id,
            new VenueBillingService.InvoiceDetails(null,"29","Arena Bengaluru","IGST")));
    }

    @Test void fullyRefundedPaymentCannotReceiveNewInvoice(){
        UUID id=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getStatus()).thenReturn(PaymentStatus.REFUNDED);
        when(orders.findById(id)).thenReturn(Optional.of(order));
        assertThrows(ConflictException.class,()->service.issueInvoice(id,
            new VenueBillingService.InvoiceDetails(null,"29","Bengaluru","CGST_SGST","29")));
        verifyNoInteractions(bookings);
    }

    @Test void aPendingRefundMustNotProduceCreditNote(){
        UUID id=UUID.randomUUID();
        PaymentRefund refund=mock(PaymentRefund.class);
        when(refund.getStatus()).thenReturn(RefundStatus.REQUESTED);
        when(refunds.findById(id)).thenReturn(Optional.of(refund));
        assertThrows(ConflictException.class,()->service.issueCreditNote(id));
    }

    @Test void profileReturnsEmptyWhenMerchantHasNotConfiguredBillingDetails(){
        when(jdbc.queryForList(contains("from venue_billing_profile where id=1"))).thenReturn(List.of());
        assertTrue(service.profile().isEmpty());
    }

    @Test void merchantProfileRejectsMalformedGstinAndMissingStateBeforeWriting(){
        var badGstin=new VenueBillingService.BillingProfile("Arena","not-a-gstin","Address","29","9983","Owner");
        assertThrows(com.jnapanam.sportszone.common.exception.BadRequestException.class,
            ()->service.updateProfile(badGstin));
        var missingState=new VenueBillingService.BillingProfile("Arena",null,"Address",null,"9983","Owner");
        assertThrows(com.jnapanam.sportszone.common.exception.BadRequestException.class,
            ()->service.updateProfile(missingState));
        verifyNoInteractions(jdbc);
    }

    @Test void customerInvoiceRequestRequiresActivePurposePolicy(){
        UUID paymentId=UUID.randomUUID(),userId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        var owner=mock(com.jnapanam.sportszone.identity.model.User.class);
        when(owner.getId()).thenReturn(userId);when(order.getUser()).thenReturn(owner);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getPurpose()).thenReturn(PaymentPurpose.BOOKING);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_purpose_policies"),eq("BOOKING"))).thenReturn(List.of());
        assertThrows(ConflictException.class,()->service.requestOwnInvoice(userId,paymentId));
        verify(jdbc,never()).queryForList(contains("from customer_billing_profiles"),any(Object[].class));
    }

    @Test void customerInvoiceRequestRequiresSavedBillingAddress(){
        UUID paymentId=UUID.randomUUID(),userId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        var owner=mock(com.jnapanam.sportszone.identity.model.User.class);
        when(owner.getId()).thenReturn(userId);when(order.getUser()).thenReturn(owner);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getPurpose()).thenReturn(PaymentPurpose.BOOKING);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_purpose_policies"),eq("BOOKING")))
            .thenReturn(List.of(Map.of("place_of_supply_state_code","29")));
        when(jdbc.queryForList(contains("from customer_billing_profiles where user_id=?"),any(Object[].class)))
            .thenReturn(List.of());
        assertThrows(ConflictException.class,()->service.requestOwnInvoice(userId,paymentId));
    }

    @Test void invoiceIssueIsIdempotentWhenAnInvoiceAlreadyExists(){
        UUID paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        Map<String,Object> existing=Map.of("documentNumber","JNZ26-00000001","state","ISSUED","totalPaise",100L);
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=? and kind='INVOICE'"),eq(paymentId)))
            .thenReturn(List.of(existing));
        assertEquals(existing,service.issueInvoice(paymentId,
            new VenueBillingService.InvoiceDetails(null,"29","Bengaluru","CGST_SGST","29")));
        verifyNoInteractions(bookings);
    }

    @Test void invoiceIssueRejectsTaxSnapshotThatDoesNotReconcileToCapturedConsideration(){
        UUID paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getBillingGrossPaise()).thenReturn(100L);
        when(order.getBillingTaxablePaise()).thenReturn(90L);
        when(order.getBillingTaxPaise()).thenReturn(10L);
        when(order.getBillingRatePercent()).thenReturn(new java.math.BigDecimal("11.111"));
        when(order.getBillingLoyaltyTenderPaise()).thenReturn(0L);
        when(order.getAmountPaise()).thenReturn(95L);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=? and kind='INVOICE'"),eq(paymentId)))
            .thenReturn(List.of());
        assertThrows(ConflictException.class,()->service.issueInvoice(paymentId,
            new VenueBillingService.InvoiceDetails(null,"29","Bengaluru","CGST_SGST","29")));
        verify(jdbc,never()).queryForList(contains("from venue_billing_profile"),any(Object[].class));
    }

    @Test void invoiceIssueRequiresCompleteMerchantLegalProfile(){
        UUID paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getBillingGrossPaise()).thenReturn(100L);
        when(order.getBillingTaxablePaise()).thenReturn(90L);
        when(order.getBillingTaxPaise()).thenReturn(10L);
        when(order.getBillingRatePercent()).thenReturn(new java.math.BigDecimal("11.111"));
        when(order.getBillingLoyaltyTenderPaise()).thenReturn(10L);
        when(order.getAmountPaise()).thenReturn(90L);
        when(order.getPurpose()).thenReturn(PaymentPurpose.MEMBERSHIP);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=? and kind='INVOICE'"),eq(paymentId)))
            .thenReturn(List.of());
        when(jdbc.queryForList(contains("from venue_billing_profile where id=1"))).thenReturn(List.of());
        assertThrows(ConflictException.class,()->service.issueInvoice(paymentId,
            new VenueBillingService.InvoiceDetails(null,"29","Bengaluru","CGST_SGST","29")));
    }

    @Test void invoiceIssueRejectsInterstateSupplyWithIntraStateTaxComponents(){
        UUID paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getBillingGrossPaise()).thenReturn(100L);
        when(order.getBillingTaxablePaise()).thenReturn(90L);
        when(order.getBillingTaxPaise()).thenReturn(10L);
        when(order.getBillingRatePercent()).thenReturn(new java.math.BigDecimal("11.111"));
        when(order.getBillingLoyaltyTenderPaise()).thenReturn(10L);
        when(order.getAmountPaise()).thenReturn(90L);
        when(order.getPurpose()).thenReturn(PaymentPurpose.MEMBERSHIP);
        when(order.getUser()).thenReturn(mock(com.jnapanam.sportszone.identity.model.User.class));
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=? and kind='INVOICE'"),eq(paymentId)))
            .thenReturn(List.of());
        when(jdbc.queryForList(contains("from venue_billing_profile where id=1"))).thenReturn(List.of(Map.of(
            "legalName","Arena Pvt Ltd","gstin","29ABCDE1234F1Z5","registeredAddress","Bengaluru",
            "stateCode","29","serviceAccountingCode","9983","signatory","Director")));
        assertThrows(com.jnapanam.sportszone.common.exception.BadRequestException.class,()->service.issueInvoice(paymentId,
            new VenueBillingService.InvoiceDetails(null,"29","Bengaluru","IGST","29")));
    }

    @Test void creditNoteRequiresAnIssuedInvoiceAndRejectsRefundBeyondInvoiceBalance(){
        UUID refundId=UUID.randomUUID(),paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getId()).thenReturn(paymentId);
        PaymentRefund refund=mock(PaymentRefund.class);
        when(refund.getStatus()).thenReturn(RefundStatus.PROCESSED);
        when(refund.getPaymentOrder()).thenReturn(order);
        when(refund.getAmountPaise()).thenReturn(150L);
        when(refunds.findById(refundId)).thenReturn(Optional.of(refund));
        when(jdbc.queryForList(contains("kind='INVOICE' and state='ISSUED'"),eq(paymentId))).thenReturn(List.of());
        assertThrows(ConflictException.class,()->service.issueCreditNote(refundId));
        when(jdbc.queryForList(contains("kind='INVOICE' and state='ISSUED'"),eq(paymentId))).thenReturn(List.of(
            Map.of("total_paise",100L,"tax_paise",10L,"document_number","JNZ26-00000001","original_data","{}")));
        when(jdbc.queryForList(contains("where refund_id=? and kind='CREDIT_NOTE'"),eq(refundId))).thenReturn(List.of());
        when(jdbc.queryForObject(contains("sum(total_paise)"),eq(Long.class),eq(paymentId))).thenReturn(0L);
        assertThrows(ConflictException.class,()->service.issueCreditNote(refundId));
    }
    @Test void adminReceiptIncludesBillingDocumentsAndRefundHistory() {
        UUID paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getReceiptNumber()).thenReturn("PN-RECEIPT-42");
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getAmountPaise()).thenReturn(12500L);
        when(order.getPurpose()).thenReturn(PaymentPurpose.MEMBERSHIP);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        List<Map<String,Object>> documents=List.of(Map.of("kind","RECEIPT","state","ISSUED"));
        List<Map<String,Object>> returns=List.of(Map.of("status","PROCESSED","amountPaise",500L));
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=?"),eq(paymentId)))
            .thenReturn(documents);
        when(jdbc.queryForList(contains("from payment_refunds where payment_order_id=?"),eq(paymentId)))
            .thenReturn(returns);

        Map<String,Object> result=service.receipt(null,paymentId,true);

        assertEquals("PN-RECEIPT-42",result.get("receiptNumber"));
        assertEquals("PAID",result.get("status"));
        assertEquals(12500L,result.get("paymentAmountPaise"));
        assertEquals(documents,result.get("documents"));
        assertEquals(returns,result.get("refunds"));
        verify(bookings,never()).findById(any());
    }

    @Test void receiptLookupReportsMissingPaymentWithoutReadingDocuments() {
        UUID paymentId=UUID.randomUUID();
        when(orders.findById(paymentId)).thenReturn(Optional.empty());

        assertThrows(com.jnapanam.sportszone.common.exception.NotFoundException.class,
            ()->service.receipt(UUID.randomUUID(),paymentId,false));

        verifyNoInteractions(jdbc,bookings);
    }

    @Test void creditNoteIssuanceIsIdempotentForTheSameRefund() {
        UUID refundId=UUID.randomUUID(),paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getId()).thenReturn(paymentId);
        PaymentRefund refund=mock(PaymentRefund.class);
        when(refund.getStatus()).thenReturn(RefundStatus.PROCESSED);
        when(refund.getPaymentOrder()).thenReturn(order);
        when(refunds.findById(refundId)).thenReturn(Optional.of(refund));
        Map<String,Object> existing=Map.of("documentNumber","JNZ26-00000009","state","ISSUED","totalPaise",500L);
        when(jdbc.queryForList(contains("kind='INVOICE' and state='ISSUED'"),eq(paymentId)))
            .thenReturn(List.of(Map.of("total_paise",1000L,"tax_paise",100L,"document_number","JNZ26-00000001","original_data","{}")));
        when(jdbc.queryForList(contains("where refund_id=? and kind='CREDIT_NOTE'"),eq(refundId)))
            .thenReturn(List.of(existing));

        assertEquals(existing,service.issueCreditNote(refundId));
        verify(jdbc,never()).update(contains("insert into venue_billing_documents"),any(Object[].class));
    }

    @Test void creditNoteProratesTaxAndPersistsIssuedDocumentForPartialRefund() {
        UUID refundId=UUID.randomUUID(),paymentId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        when(order.getId()).thenReturn(paymentId);
        PaymentRefund refund=mock(PaymentRefund.class);
        when(refund.getStatus()).thenReturn(RefundStatus.PROCESSED);
        when(refund.getPaymentOrder()).thenReturn(order);
        when(refund.getAmountPaise()).thenReturn(500L);
        when(refund.getReason()).thenReturn("No-show refund");
        when(refunds.findById(refundId)).thenReturn(Optional.of(refund));
        String original="{\"componentMode\":\"CGST_SGST\",\"supplier\":{\"legalName\":\"Arena Pvt Ltd\"},\"recipientName\":\"Customer\",\"recipientAddress\":\"Bengaluru\",\"recipientStateCode\":\"29\",\"placeOfSupplyStateCode\":\"29\",\"recipientGstin\":null}";
        when(jdbc.queryForList(contains("kind='INVOICE' and state='ISSUED'"),eq(paymentId)))
            .thenReturn(List.of(Map.of("total_paise",1000L,"tax_paise",100L,"document_number","JNZ26-00000001","original_data",original)));
        when(jdbc.queryForList(contains("where refund_id=? and kind='CREDIT_NOTE'"),eq(refundId)))
            .thenReturn(List.of());
        when(jdbc.queryForObject(contains("sum(total_paise)"),eq(Long.class),eq(paymentId))).thenReturn(0L);
        when(jdbc.queryForObject(contains("sum(tax_paise)"),eq(Long.class),eq(paymentId))).thenReturn(0L);
        when(jdbc.queryForObject("select nextval('venue_billing_document_seq')",Long.class)).thenReturn(10L);

        Map<String,Object> result=service.issueCreditNote(refundId);

        assertEquals("ISSUED",result.get("state"));
        assertEquals(500L,result.get("totalPaise"));
        verify(jdbc).update(contains("insert into venue_billing_documents"),any(Object[].class));
        verify(jdbc).update(contains("insert into venue_billing_email_deliveries"),any(Object[].class));
    }

    @Test void validInterstateInvoiceIssuesWithIgstAndQueuesDelivery() {
        UUID paymentId=UUID.randomUUID(),referenceId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        var customer=mock(com.jnapanam.sportszone.identity.model.User.class);
        when(customer.getFullName()).thenReturn("Customer One");
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getPurpose()).thenReturn(PaymentPurpose.MEMBERSHIP);
        when(order.getReferenceId()).thenReturn(referenceId);
        when(order.getUser()).thenReturn(customer);
        when(order.getReceiptNumber()).thenReturn("PN-RECEIPT-100");
        when(order.getOriginalAmountPaise()).thenReturn(11000L);
        when(order.getAmountPaise()).thenReturn(11000L);
        when(order.getDiscountPaise()).thenReturn(0L);
        when(order.getLoyaltyPointsUsed()).thenReturn(0L);
        when(order.getBillingGrossPaise()).thenReturn(11000L);
        when(order.getBillingTaxablePaise()).thenReturn(10000L);
        when(order.getBillingTaxPaise()).thenReturn(1000L);
        when(order.getBillingRatePercent()).thenReturn(new java.math.BigDecimal("10.00"));
        when(order.getBillingLoyaltyTenderPaise()).thenReturn(0L);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=? and kind='INVOICE'"),eq(paymentId)))
            .thenReturn(List.of());
        when(jdbc.queryForList(contains("from venue_billing_profile where id=1"))).thenReturn(List.of(Map.of(
            "legalName","Arena Pvt Ltd","gstin","29ABCDE1234F1Z5","registeredAddress","Bengaluru",
            "stateCode","29","serviceAccountingCode","9983","signatory","Director")));
        when(jdbc.queryForObject("select coalesce(e_invoice_applicable,false) from venue_billing_profile where id=1",Boolean.class))
            .thenReturn(false);
        when(jdbc.queryForObject(contains("select p.name from customer_memberships"),eq(String.class),eq(referenceId)))
            .thenReturn("Annual Membership");
        when(jdbc.queryForObject("select nextval('venue_billing_document_seq')",Long.class)).thenReturn(12L);

        var result=service.issueInvoice(paymentId,
            new VenueBillingService.InvoiceDetails("27ABCDE1234F1Z5","27","Mumbai","IGST","27"));

        assertEquals("ISSUED",result.get("state"));
        assertEquals(11000L,result.get("totalPaise"));
        assertEquals("JNZ26-00000012",result.get("documentNumber"));
        verify(jdbc).update(contains("insert into venue_billing_documents"),any(Object[].class));
        verify(jdbc).update(contains("insert into venue_billing_email_deliveries"),any(Object[].class));
    }

    @Test void validIntrastateInvoiceSplitsOddTaxPaiseWithoutLosingTheRemainder() throws Exception {
        UUID paymentId=UUID.randomUUID(),referenceId=UUID.randomUUID();
        PaymentOrder order=mock(PaymentOrder.class);
        var customer=mock(com.jnapanam.sportszone.identity.model.User.class);
        when(customer.getFullName()).thenReturn("Customer Two");
        when(order.getStatus()).thenReturn(PaymentStatus.PAID);
        when(order.getPurpose()).thenReturn(PaymentPurpose.MEMBERSHIP);
        when(order.getReferenceId()).thenReturn(referenceId);
        when(order.getUser()).thenReturn(customer);
        when(order.getReceiptNumber()).thenReturn("PN-RECEIPT-101");
        when(order.getOriginalAmountPaise()).thenReturn(11001L);
        when(order.getAmountPaise()).thenReturn(11001L);
        when(order.getDiscountPaise()).thenReturn(0L);
        when(order.getLoyaltyPointsUsed()).thenReturn(0L);
        when(order.getBillingGrossPaise()).thenReturn(11001L);
        when(order.getBillingTaxablePaise()).thenReturn(10000L);
        when(order.getBillingTaxPaise()).thenReturn(1001L);
        when(order.getBillingRatePercent()).thenReturn(new java.math.BigDecimal("10.01"));
        when(order.getBillingLoyaltyTenderPaise()).thenReturn(0L);
        when(orders.findById(paymentId)).thenReturn(Optional.of(order));
        when(jdbc.queryForList(contains("from venue_billing_documents where payment_order_id=? and kind='INVOICE'"),eq(paymentId)))
            .thenReturn(List.of());
        when(jdbc.queryForList(contains("from venue_billing_profile where id=1"))).thenReturn(List.of(Map.of(
            "legalName","Arena Pvt Ltd","gstin","29ABCDE1234F1Z5","registeredAddress","Bengaluru",
            "stateCode","29","serviceAccountingCode","9983","signatory","Director")));
        when(jdbc.queryForObject("select coalesce(e_invoice_applicable,false) from venue_billing_profile where id=1",Boolean.class))
            .thenReturn(false);
        when(jdbc.queryForObject(contains("select p.name from customer_memberships"),eq(String.class),eq(referenceId)))
            .thenReturn("Monthly Membership");
        when(jdbc.queryForObject("select nextval('venue_billing_document_seq')",Long.class)).thenReturn(13L);

        service.issueInvoice(paymentId,
            new VenueBillingService.InvoiceDetails(null,"29","Bengaluru","CGST_SGST","29"));

        org.mockito.ArgumentCaptor<Object[]> inserted=org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("insert into venue_billing_documents"),inserted.capture());
        String snapshot=(String)inserted.getValue()[9];
        Map<?,?> details=new ObjectMapper().readValue(snapshot,Map.class);
        assertEquals(500,details.get("cgstPaise"));
        assertEquals(501,details.get("sgstPaise"));
        assertEquals(0,details.get("igstPaise"));
        assertEquals(11001,details.get("totalPaise"));
    }
}
