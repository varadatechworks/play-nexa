package com.jnapanam.sportszone.payment.subscription;

import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecurringSubscriptionServiceTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final RazorpaySubscriptionsClient gateway=mock(RazorpaySubscriptionsClient.class);

    @Test void configurationReportsFeatureAndProviderState(){
        when(gateway.configured()).thenReturn(true);
        var service=new RecurringSubscriptionService(db,gateway,true);
        assertEquals(Map.of("enabled",true,"providerConfigured",true),service.configuration());
        verify(gateway).configured();
    }

    @Test void toPaiseAcceptsWholeAndTwoDecimalRupeeAmounts(){
        assertEquals(1200L,RecurringSubscriptionService.toPaise(new BigDecimal("12")));
        assertEquals(1234L,RecurringSubscriptionService.toPaise(new BigDecimal("12.34")));
    }

    @Test void toPaiseRejectsFractionalPaise(){
        assertThrows(BadRequestException.class,
            ()->RecurringSubscriptionService.toPaise(new BigDecimal("12.345")));
    }

    @Test void installmentTotalAcceptsExactAndOnePaiseRoundingDifference(){
        assertDoesNotThrow(()->RecurringSubscriptionService.requireInstallmentTotal(5000,2,new BigDecimal("100.00")));
        assertDoesNotThrow(()->RecurringSubscriptionService.requireInstallmentTotal(3333,3,new BigDecimal("100.00")));
    }

    @Test void installmentTotalRejectsInvalidFeeCyclesAndAmountMismatch(){
        assertThrows(BadRequestException.class,()->RecurringSubscriptionService.requireInstallmentTotal(99,2,new BigDecimal("100.00")));
        assertThrows(BadRequestException.class,()->RecurringSubscriptionService.requireInstallmentTotal(5000,1,new BigDecimal("100.00")));
        assertThrows(BadRequestException.class,()->RecurringSubscriptionService.requireInstallmentTotal(3000,3,new BigDecimal("100.00")));
        assertThrows(BadRequestException.class,()->RecurringSubscriptionService.requireInstallmentTotal(Long.MAX_VALUE,2,new BigDecimal("100.00")));
    }

    @Test void offeringsOnlyReturnsEnabledRowsForCustomers(){
        when(db.queryForList(contains("where enabled=true order by title"))).thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,false);
        assertTrue(service.offerings(false).isEmpty());
        verify(db).queryForList(contains("where enabled=true order by title"));
    }

    @Test void invalidOfferingIsRejectedBeforeDatabaseOrProviderCalls(){
        var service=new RecurringSubscriptionService(db,gateway,true);
        assertThrows(BadRequestException.class,()->service.configure(null));
        assertThrows(BadRequestException.class,()->service.configure(
            new RecurringSubscriptionService.OfferingRequest("UNKNOWN",UUID.randomUUID(),"Plan",5000,"monthly",1,12)));
        verifyNoInteractions(db,gateway);
    }

    @Test void disabledRecurringBillingCannotStart(){
        var service=new RecurringSubscriptionService(db,gateway,false);
        assertThrows(ConflictException.class,()->service.start(UUID.randomUUID(),
            new RecurringSubscriptionService.StartRequest(UUID.randomUUID(),UUID.randomUUID(),true),"https://arena.example"));
        verifyNoInteractions(db,gateway);
    }

    @Test void recurringBillingRequiresConfiguredGatewayAndExplicitConsent(){
        UUID owner=UUID.randomUUID();
        var request=new RecurringSubscriptionService.StartRequest(UUID.randomUUID(),UUID.randomUUID(),true);
        var unconfigured=new RecurringSubscriptionService(db,gateway,true);
        when(gateway.configured()).thenReturn(false);
        assertThrows(ConflictException.class,()->unconfigured.start(owner,request,"https://arena.example"));
        when(gateway.configured()).thenReturn(true);
        assertThrows(BadRequestException.class,()->unconfigured.start(owner,
            new RecurringSubscriptionService.StartRequest(request.offeringId(),request.referenceId(),false),"https://arena.example"));
        verifyNoInteractions(db);
    }

    @Test void missingOfferingCannotBeEnabled(){
        UUID id=UUID.randomUUID();
        when(db.update("update recurring_offerings set enabled=? where id=?",true,id)).thenReturn(0);
        var service=new RecurringSubscriptionService(db,gateway,true);
        assertThrows(NotFoundException.class,()->service.setEnabled(id,true));
    }

    @Test void existingOfferingCanBeEnabledOrDisabled(){
        UUID id=UUID.randomUUID();
        when(db.update("update recurring_offerings set enabled=? where id=?",true,id)).thenReturn(1);
        when(db.update("update recurring_offerings set enabled=? where id=?",false,id)).thenReturn(1);
        var service=new RecurringSubscriptionService(db,gateway,true);
        assertDoesNotThrow(()->service.setEnabled(id,true));
        assertDoesNotThrow(()->service.setEnabled(id,false));
    }

    @Test void nonOwnerCannotCancelAnotherCustomersSubscription() {
        UUID owner=UUID.randomUUID(),other=UUID.randomUUID(),id=UUID.randomUUID();
        when(db.queryForList(contains("where id=? and owner_id=?"),any(Object[].class))).thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(NotFoundException.class,()->service.cancel(other,id,false));

        verify(gateway,never()).cancel(anyString());
        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void cancellingTerminalSubscriptionIsIdempotentWithoutProviderCall() {
        UUID owner=UUID.randomUUID(),id=UUID.randomUUID();
        when(db.queryForList(contains("where id=? and owner_id=?"),any(Object[].class)))
            .thenReturn(List.of(Map.of("status","CANCELLED","provider_subscription_id","sub_terminal")));
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertDoesNotThrow(()->service.cancel(owner,id,false));

        verify(gateway,never()).cancel(anyString());
        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void activeSubscriptionIsCancelledAtProviderBeforeLocalStatusChanges() {
        UUID owner=UUID.randomUUID(),id=UUID.randomUUID();
        when(db.queryForList(contains("where id=? and owner_id=?"),any(Object[].class)))
            .thenReturn(List.of(Map.of("status","AUTHENTICATED","provider_subscription_id","sub_active")));
        var service=new RecurringSubscriptionService(db,gateway,true);
        var order=inOrder(gateway,db);

        service.cancel(owner,id,false);

        order.verify(gateway).cancel("sub_active");
        order.verify(db).update(contains("set status='CANCELLED'"),eq(id));
    }

    @Test void malformedCheckoutTokenIsRejectedBeforeDatabaseLookup() {
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(NotFoundException.class,()->service.checkout("short-token"));

        verifyNoInteractions(db,gateway);
    }

    @Test void customerChargeHistoryIsScopedToTheAuthenticatedOwner() {
        UUID owner=UUID.randomUUID();
        when(db.queryForList(contains("where a.owner_id=?"),eq(owner))).thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertTrue(service.charges(owner,false).isEmpty());

        verify(db).queryForList(contains("where a.owner_id=?"),eq(owner));
    }

    @Test void recurringAuthorizationRejectsProviderSubscriptionMismatch() {
        UUID agreementId=UUID.randomUUID();
        String token="A".repeat(43);
        when(db.queryForList(contains("authorization_token_hash"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",agreementId,"provider_subscription_id","sub_expected")));
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(BadRequestException.class,
            ()->service.verifiedAuthorization(token,"pay_12345","sub_attacker","signature"));

        verify(gateway,never()).sign(anyString());
        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void recurringAuthorizationVerifiesSignatureBeforeMarkingAgreementAuthenticated() {
        UUID agreementId=UUID.randomUUID();
        String token="B".repeat(43);
        String paymentId="pay_12345";
        String providerId="sub_expected";
        String signature="server-verified-signature";
        when(db.queryForList(contains("authorization_token_hash"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",agreementId,"provider_subscription_id",providerId)));
        when(gateway.sign(paymentId+"|"+providerId)).thenReturn(signature);
        var service=new RecurringSubscriptionService(db,gateway,true);

        service.verifiedAuthorization(token,paymentId,providerId,signature);

        verify(gateway).sign(paymentId+"|"+providerId);
        verify(db).update(contains("status='AUTHENTICATED'"),eq(agreementId));
    }

    @Test void recurringAuthorizationRejectsInvalidSignatureWithoutChangingAgreement() {
        UUID agreementId=UUID.randomUUID();
        String token="C".repeat(43);
        String paymentId="pay_12345";
        String providerId="sub_expected";
        when(db.queryForList(contains("authorization_token_hash"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",agreementId,"provider_subscription_id",providerId)));
        when(gateway.sign(paymentId+"|"+providerId)).thenReturn("correct-signature");
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(BadRequestException.class,
            ()->service.verifiedAuthorization(token,paymentId,providerId,"incorrect-signature"));

        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void administratorChargeHistoryUsesUnrestrictedAdminQuery() {
        when(db.queryForList(contains("order by c.charged_at desc limit 500"))).thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertTrue(service.charges(null,true).isEmpty());

        verify(db).queryForList(contains("order by c.charged_at desc limit 500"));
    }

    @Test void providerCancellationFailureDoesNotMarkSubscriptionCancelledLocally() {
        UUID owner=UUID.randomUUID(),id=UUID.randomUUID();
        when(db.queryForList(contains("where id=? and owner_id=?"),any(Object[].class)))
            .thenReturn(List.of(Map.of("status","AUTHENTICATED","provider_subscription_id","sub_provider_error")));
        doThrow(new IllegalStateException("provider unavailable")).when(gateway).cancel("sub_provider_error");
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(IllegalStateException.class,()->service.cancel(owner,id,false));

        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void recurringMembershipPriceMustMatchTheActivePlanBeforeProviderPlanCreation() {
        UUID planId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(db.queryForList(contains("from membership_plans where id=?"),eq(planId)))
            .thenReturn(List.of(Map.of("code","MONTHLY","name","Monthly","duration_days",30,
                "status","ACTIVE","price",new BigDecimal("100.00"))));
        var service=new RecurringSubscriptionService(db,gateway,true);
        var request=new RecurringSubscriptionService.OfferingRequest(
            "MEMBERSHIP",planId,"Monthly recurring",9999,"monthly",1,12);

        assertThrows(BadRequestException.class,()->service.configure(request));

        verify(gateway,never()).plan(anyString(),anyLong(),anyString(),anyInt());
        verify(db,never()).update(contains("insert into recurring_offerings"),any(Object[].class));
    }

    @Test void recurringMembershipDurationMustMatchItsBillingInterval() {
        UUID planId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(db.queryForList(contains("from membership_plans where id=?"),eq(planId)))
            .thenReturn(List.of(Map.of("code","ANNUAL","name","Annual","duration_days",365,
                "status","ACTIVE","price",new BigDecimal("100.00"))));
        var service=new RecurringSubscriptionService(db,gateway,true);
        var request=new RecurringSubscriptionService.OfferingRequest(
            "MEMBERSHIP",planId,"Annual recurring",10000,"monthly",1,12);

        assertThrows(BadRequestException.class,()->service.configure(request));

        verify(gateway,never()).plan(anyString(),anyLong(),anyString(),anyInt());
    }

    @Test void recurringTrainingInstallmentsMustReconcileToTheBatchFee() {
        UUID batchId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(db.queryForList(contains("from training_batches where id=?"),eq(batchId)))
            .thenReturn(List.of(Map.of("name","Junior batch","fee",new BigDecimal("100.00"),
                "status","ACTIVE","start_date",java.sql.Date.valueOf("2026-12-01"),
                "end_date",java.sql.Date.valueOf("2027-12-01"))));
        var service=new RecurringSubscriptionService(db,gateway,true);
        var request=new RecurringSubscriptionService.OfferingRequest(
            "TRAINING",batchId,"Training installments",3000,"monthly",1,3);

        assertThrows(BadRequestException.class,()->service.configure(request));

        verify(gateway,never()).plan(anyString(),anyLong(),anyString(),anyInt());
    }

    @Test void duplicateRecurringOfferingIsRejectedBeforeCreatingAnotherProviderPlan() {
        UUID planId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(db.queryForList(contains("from membership_plans where id=?"),eq(planId)))
            .thenReturn(List.of(Map.of("code","MONTHLY","name","Monthly","duration_days",30,
                "status","ACTIVE","price",new BigDecimal("100.00"))));
        when(db.queryForObject(contains("select count(*) from recurring_offerings"),eq(Integer.class),
            eq("MEMBERSHIP"),eq(planId))).thenReturn(1);
        var service=new RecurringSubscriptionService(db,gateway,true);
        var request=new RecurringSubscriptionService.OfferingRequest(
            "MEMBERSHIP",planId,"Monthly recurring",10000,"monthly",1,12);

        assertThrows(ConflictException.class,()->service.configure(request));

        verify(gateway,never()).plan(anyString(),anyLong(),anyString(),anyInt());
        verify(db,never()).update(contains("insert into recurring_offerings"),any(Object[].class));
    }

    @Test void expiredOrUnknownAuthorizationTokenCannotExposeCheckoutDetails() {
        String validShape="D".repeat(43);
        when(db.queryForList(contains("authorization_expires_at>now()"),any(Object[].class)))
            .thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(NotFoundException.class,()->service.checkout(validShape));

        verify(gateway,never()).key();
    }

    @Test void authorizationRejectsMalformedPaymentIdsAndMissingSignatures() {
        UUID agreementId=UUID.randomUUID();
        String token="E".repeat(43);
        String providerId="sub_expected";
        when(db.queryForList(contains("authorization_token_hash"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",agreementId,"provider_subscription_id",providerId)));
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(BadRequestException.class,
            ()->service.verifiedAuthorization(token,"x",providerId,"signature"));
        assertThrows(BadRequestException.class,
            ()->service.verifiedAuthorization(token,"pay_12345",providerId,null));

        verify(gateway,never()).sign(anyString());
        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void ownerChargeHistoryNeverUsesTheAdministrativeUnscopedQuery() {
        UUID owner=UUID.randomUUID();
        when(db.queryForList(contains("where a.owner_id=?"),eq(owner))).thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,true);

        service.charges(owner,false);

        verify(db,never()).queryForList(contains("join users u on u.id=a.owner_id order by"));
    }

    @Test void startingRecurringMembershipStoresOnlyHashedAuthorizationTokenAndReturnsCheckoutLink() throws Exception {
        UUID owner=UUID.randomUUID(),offeringId=UUID.randomUUID(),membershipId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(gateway.subscription("plan_monthly",12,membershipId.toString())).thenReturn("sub_created");
        when(db.queryForList(contains("select * from recurring_offerings where id=? and enabled=true"),any(Object[].class)))
            .thenReturn(List.of(Map.of("kind","MEMBERSHIP","reference_id",membershipId,
                "razorpay_plan_id","plan_monthly","total_cycles",12)));
        when(db.queryForList(contains("select m.id from customer_memberships"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",membershipId)));
        when(db.queryForObject(contains("from payment_orders"),eq(Integer.class),eq("MEMBERSHIP"),eq(membershipId)))
            .thenReturn(0);
        when(db.queryForList(contains("from recurring_agreements where kind=?"),any(Object[].class)))
            .thenReturn(List.of());
        var service=new RecurringSubscriptionService(db,gateway,true);

        var result=service.start(owner,
            new RecurringSubscriptionService.StartRequest(offeringId,membershipId,true),
            "https://arena.example/");

        assertEquals("CREATED",result.status());
        assertTrue(result.checkoutUrl().startsWith("https://arena.example/api/v1/public/subscriptions/checkout/"));
        String token=result.checkoutUrl().substring(result.checkoutUrl().lastIndexOf('/')+1);
        assertEquals(43,token.length());
        verify(gateway).subscription("plan_monthly",12,membershipId.toString());
        org.mockito.ArgumentCaptor<Object[]> inserted=org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(db).update(contains("insert into recurring_agreements"),inserted.capture());
        String tokenHash=java.util.HexFormat.of().formatHex(
            java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(java.util.Arrays.asList(inserted.getValue()).contains(tokenHash));
        assertFalse(java.util.Arrays.asList(inserted.getValue()).contains(token),
            "the raw authorization token must never be persisted");
        verify(db).update(contains("update customer_memberships set payment_expires_at"),any(Object[].class));
    }

    @Test void recurringStartRejectsAnExistingOneTimePaymentBeforeCreatingProviderSubscription() {
        UUID owner=UUID.randomUUID(),offeringId=UUID.randomUUID(),membershipId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(db.queryForList(contains("select * from recurring_offerings where id=? and enabled=true"),any(Object[].class)))
            .thenReturn(List.of(Map.of("kind","MEMBERSHIP","reference_id",membershipId,
                "razorpay_plan_id","plan_monthly","total_cycles",12)));
        when(db.queryForList(contains("select m.id from customer_memberships"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",membershipId)));
        when(db.queryForObject(contains("from payment_orders"),eq(Integer.class),eq("MEMBERSHIP"),eq(membershipId)))
            .thenReturn(1);
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(ConflictException.class,()->service.start(owner,
            new RecurringSubscriptionService.StartRequest(offeringId,membershipId,true),"https://arena.example"));

        verify(gateway,never()).subscription(anyString(),anyInt(),anyString());
        verify(db,never()).update(contains("insert into recurring_agreements"),any(Object[].class));
    }

    @Test void recurringStartRejectsAnExistingAgreementBeforeCreatingAnotherProviderSubscription() {
        UUID owner=UUID.randomUUID(),offeringId=UUID.randomUUID(),membershipId=UUID.randomUUID();
        when(gateway.configured()).thenReturn(true);
        when(db.queryForList(contains("select * from recurring_offerings where id=? and enabled=true"),any(Object[].class)))
            .thenReturn(List.of(Map.of("kind","MEMBERSHIP","reference_id",membershipId,
                "razorpay_plan_id","plan_monthly","total_cycles",12)));
        when(db.queryForList(contains("select m.id from customer_memberships"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",membershipId)));
        when(db.queryForObject(contains("from payment_orders"),eq(Integer.class),eq("MEMBERSHIP"),eq(membershipId)))
            .thenReturn(0);
        when(db.queryForList(contains("from recurring_agreements where kind=?"),any(Object[].class)))
            .thenReturn(List.of(Map.of("id",UUID.randomUUID())));
        var service=new RecurringSubscriptionService(db,gateway,true);

        assertThrows(ConflictException.class,()->service.start(owner,
            new RecurringSubscriptionService.StartRequest(offeringId,membershipId,true),"https://arena.example"));

        verify(gateway,never()).subscription(anyString(),anyInt(),anyString());
        verify(db,never()).update(contains("insert into recurring_agreements"),any(Object[].class));
    }
}
