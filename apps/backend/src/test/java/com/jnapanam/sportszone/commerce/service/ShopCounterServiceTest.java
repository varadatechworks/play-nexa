package com.jnapanam.sportszone.commerce.service;

import com.jnapanam.sportszone.commerce.dto.ShopCounterDtos.*;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShopCounterServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final NotificationService notifications=mock(NotificationService.class);
    private final ShopCounterService service=new ShopCounterService(jdbc,notifications);

    @Test void walkInSaleRejectsUnsupportedPaymentMethodBeforeStockLookup(){
        var request=new WalkInSaleRequest(null,"Customer",null,"WALLET",null,
            List.of(new SaleItemRequest(UUID.randomUUID(),1)));
        assertThrows(ConflictException.class,()->service.sale(UUID.randomUUID(),request));
        verifyNoInteractions(jdbc,notifications);
    }

    @Test void returnRejectsUnsupportedSourceAndResolutionBeforeDatabaseAccess(){
        UUID source=UUID.randomUUID(),variant=UUID.randomUUID();
        var invalidSource=new ReturnRequest("BOOKING",source,variant,1,"REFUND",null,"Customer request");
        assertThrows(ConflictException.class,()->service.createReturn(UUID.randomUUID(),invalidSource));
        var invalidResolution=new ReturnRequest("ORDER",source,variant,1,"CASHBACK",null,"Customer request");
        assertThrows(ConflictException.class,()->service.createReturn(UUID.randomUUID(),invalidResolution));
        verifyNoInteractions(jdbc,notifications);
    }

    @Test void cancelledOrderCannotBeReturned(){
        UUID source=UUID.randomUUID(),variant=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(source)))
            .thenReturn(List.of(Map.of("status","CANCELLED","payment_status","PAID")));
        var request=new ReturnRequest("ORDER",source,variant,1,"REFUND",null,"Customer request");
        assertThrows(ConflictException.class,()->service.createReturn(UUID.randomUUID(),request));
    }

    @Test void unpaidSaleCannotBeReturned(){
        UUID source=UUID.randomUUID(),variant=UUID.randomUUID();
        when(jdbc.queryForList(contains("from shop_counter_sales where id=? for update"),eq(source)))
            .thenReturn(List.of(Map.of("payment_status","UNPAID")));
        var request=new ReturnRequest("SALE",source,variant,1,"REFUND",null,"Customer request");
        assertThrows(ConflictException.class,()->service.createReturn(UUID.randomUUID(),request));
    }

    @Test void cancelledOrDeliveredOrderCannotReceiveCounterPayment(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("status","CANCELLED","payment_method","PAY_AT_PICKUP","payment_status","UNPAID")));
        assertThrows(ConflictException.class,()->service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CASH",null)));
    }

    @Test void nonPayAtPickupOrderCannotReceiveCounterPayment(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("status","PLACED","payment_method","CARD","payment_status","UNPAID")));
        assertThrows(ConflictException.class,()->service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CASH",null)));
    }

    @Test void orderPaymentIsIdempotentWhenAlreadyPaid(){
        UUID id=UUID.randomUUID();
        Map<String,Object> paid=Map.of("status","CONFIRMED","payment_method","PAY_AT_PICKUP","payment_status","PAID");
        when(jdbc.queryForList(contains("from commerce_orders where id=?"),eq(id))).thenReturn(List.of(paid));
        assertEquals("PAID",service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CASH",null)).get("payment_status"));
    }

    @Test void counterFulfilmentRequiresPaymentAndReadyForPickup(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("payment_status","UNPAID","status","READY_FOR_PICKUP","fulfilment_type","PICKUP")));
        assertThrows(ConflictException.class,()->service.fulfil(UUID.randomUUID(),id));
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("payment_status","PAID","status","PLACED","fulfilment_type","DELIVERY")));
        assertThrows(ConflictException.class,()->service.fulfil(UUID.randomUUID(),id));
    }

    @Test void orderAndSaleItemsRequireAnExistingParent(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=?"),eq(id))).thenReturn(List.of());
        assertThrows(NotFoundException.class,()->service.orderItems(id));
        when(jdbc.queryForList(contains("from shop_counter_sales where id=?"),eq(id))).thenReturn(List.of());
        assertThrows(NotFoundException.class,()->service.saleItems(id));
    }


    @Test void walkInSaleRejectsMissingVariantAndInsufficientStock(){
        UUID variant=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_variants"),eq(variant))).thenReturn(List.of());
        var missing=new WalkInSaleRequest(null,"Walk-in",null,"CASH",null,List.of(new SaleItemRequest(variant,1)));
        assertThrows(com.jnapanam.sportszone.common.exception.NotFoundException.class,()->service.sale(UUID.randomUUID(),missing));
        when(jdbc.queryForList(contains("from commerce_variants"),eq(variant)))
            .thenReturn(List.of(Map.of("stock_quantity",1,"product_name","Ball")));
        var tooMany=new WalkInSaleRequest(null,"Walk-in",null,"CASH",null,List.of(new SaleItemRequest(variant,2)));
        assertThrows(ConflictException.class,()->service.sale(UUID.randomUUID(),tooMany));
    }

    @Test void walkInSaleRejectsStockChangedDuringCommit(){
        UUID variant=UUID.randomUUID(),product=UUID.randomUUID();
        Map<String,Object> row=Map.of("stock_quantity",10,"price_paise",1000L,"tax_percent",5.0,
            "product_id",product,"sku","BALL-1","product_name","Ball","variant_label","Size 5");
        when(jdbc.queryForList(contains("from commerce_variants"),eq(variant))).thenReturn(List.of(row));
        when(jdbc.update(contains("update commerce_variants set stock_quantity=stock_quantity-?"),any(Object[].class))).thenReturn(0);
        var request=new WalkInSaleRequest(null,"Walk-in",null,"CASH",null,List.of(new SaleItemRequest(variant,1)));
        assertThrows(ConflictException.class,()->service.sale(UUID.randomUUID(),request));
    }

    @Test void counterPaymentRejectsInvalidMethodAndOverlongReference(){
        UUID id=UUID.randomUUID();
        Map<String,Object> order=Map.of("status","PLACED","payment_method","PAY_AT_PICKUP","payment_status","UNPAID");
        when(jdbc.queryForList(contains("from commerce_orders where id=?"),eq(id))).thenReturn(List.of(order));
        assertThrows(ConflictException.class,()->service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CHEQUE",null)));
        assertThrows(ConflictException.class,()->service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CASH","x".repeat(121))));
        verify(jdbc,never()).update(contains("update commerce_orders set payment_status='PAID'"),any(Object[].class));
    }

    @Test void counterPaymentRaceReturnsThePersistedPaidOrderWithoutDoubleCollection(){
        UUID id=UUID.randomUUID();
        Map<String,Object> before=Map.of("status","PLACED","payment_method","PAY_AT_PICKUP","payment_status","UNPAID");
        Map<String,Object> after=Map.of("status","CONFIRMED","payment_method","PAY_AT_PICKUP","payment_status","PAID");
        when(jdbc.queryForList(contains("from commerce_orders where id=?"),eq(id))).thenReturn(List.of(before),List.of(after));
        when(jdbc.update(contains("update commerce_orders set payment_status='PAID'"),any(Object[].class))).thenReturn(0);
        assertEquals("PAID",service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CASH",null)).get("payment_status"));
    }

    @Test void successfulCounterPaymentAndPickupHandoverNotifyTheCustomer(){
        UUID id=UUID.randomUUID(),user=UUID.randomUUID(),actor=UUID.randomUUID();
        Map<String,Object> before=new java.util.HashMap<>();
        before.put("status","PLACED");before.put("payment_method","PAY_AT_PICKUP");before.put("payment_status","UNPAID");
        before.put("user_id",user);before.put("order_number","PX-100");
        Map<String,Object> paid=new java.util.HashMap<>(before);paid.put("status","CONFIRMED");paid.put("payment_status","PAID");
        when(jdbc.queryForList(contains("from commerce_orders where id=?"),eq(id))).thenReturn(List.of(before),List.of(paid));
        when(jdbc.update(contains("update commerce_orders set payment_status='PAID'"),any(Object[].class))).thenReturn(1);
        assertEquals("PAID",service.collectOrderPayment(actor,id,new CounterPaymentRequest("UPI","upi-ref")).get("payment_status"));
        verify(notifications).lifecycle(eq(user),eq("COMMERCE"),eq("Shop payment collected"),contains("PX-100"));

        Map<String,Object> ready=new java.util.HashMap<>(paid);ready.put("status","READY_FOR_PICKUP");ready.put("fulfilment_type","PICKUP");
        Map<String,Object> delivered=new java.util.HashMap<>(ready);delivered.put("status","DELIVERED");
        when(jdbc.queryForList(contains("from commerce_orders where id=?"),eq(id))).thenReturn(List.of(ready),List.of(delivered));
        when(jdbc.update(contains("update commerce_orders set status='DELIVERED'"),any(Object[].class))).thenReturn(1);
        assertEquals("DELIVERED",service.fulfil(actor,id).get("status"));
        verify(notifications).lifecycle(eq(user),eq("COMMERCE"),eq("Shop order delivered"),contains("PX-100"));
    }

    @Test void pendingRefundCanBeApprovedAndReturnsPersistedState() {
        UUID id=UUID.randomUUID(),approver=UUID.randomUUID();
        stubReturnStates(id,"PENDING_APPROVAL","APPROVED");
        assertEquals("APPROVED",service.approveRefund(approver,id).status());
        verify(jdbc).update(contains("set status='APPROVED'"),eq(approver),eq(id));
    }

    @Test void pendingRefundCanBeRejectedAndReturnsPersistedState() {
        UUID id=UUID.randomUUID(),approver=UUID.randomUUID();
        stubReturnStates(id,"PENDING_APPROVAL","REJECTED");
        assertEquals("REJECTED",service.rejectRefund(approver,id).status());
        verify(jdbc).update(contains("set status='REJECTED'"),eq(approver),eq(id));
    }

    @Test void approvedRefundCanBeCompletedAndPreservesOriginalApprover() {
        UUID id=UUID.randomUUID(),approver=UUID.randomUUID();
        stubReturnStates(id,"APPROVED","COMPLETED");
        assertEquals("COMPLETED",service.completeRefund(approver,id).status());
        verify(jdbc).update(contains("set status='COMPLETED',approved_by=coalesce(approved_by,?)"),eq(approver),eq(id));
    }

    @Test void pendingRefundCannotBeCompletedBeforeApproval() {
        UUID id=UUID.randomUUID();
        stubReturnStates(id,"PENDING_APPROVAL");
        assertThrows(ConflictException.class,()->service.completeRefund(UUID.randomUUID(),id));
        verify(jdbc,never()).update(contains("set status='COMPLETED'"),any(Object[].class));
    }

    private void stubReturnStates(UUID id,String... statuses) {
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        when(jdbc.query(anyString(),any(org.springframework.jdbc.core.RowMapper.class),eq(id))).thenAnswer(invocation->{
            int index=Math.min(calls.getAndIncrement(),statuses.length-1);
            var mapper=(org.springframework.jdbc.core.RowMapper<ReturnResponse>)invocation.getArgument(1);
            java.sql.ResultSet rs=mock(java.sql.ResultSet.class);
            UUID source=UUID.randomUUID(),variant=UUID.randomUUID(),requester=UUID.randomUUID();
            when(rs.getTimestamp("reviewed_at")).thenReturn(null);
            when(rs.getTimestamp("completed_at")).thenReturn(null);
            when(rs.getTimestamp("requested_at")).thenReturn(java.sql.Timestamp.from(java.time.Instant.now()));
            when(rs.getObject("id",UUID.class)).thenReturn(id);
            when(rs.getObject("source_id",UUID.class)).thenReturn(source);
            when(rs.getObject("variant_id",UUID.class)).thenReturn(variant);
            when(rs.getObject("replacement_variant_id",UUID.class)).thenReturn(null);
            when(rs.getObject("requested_by",UUID.class)).thenReturn(requester);
            when(rs.getObject("approved_by",UUID.class)).thenReturn(null);
            when(rs.getString("source_type")).thenReturn("ORDER");
            when(rs.getString("resolution")).thenReturn("REFUND");
            when(rs.getString("reason")).thenReturn("Customer request");
            when(rs.getString("status")).thenReturn(statuses[index]);
            when(rs.getInt("quantity")).thenReturn(1);
            when(rs.getLong("amount_paise")).thenReturn(500L);
            return List.of(mapper.mapRow(rs,0));
        });
    }

    @Test void returnRequiresExistingPaidSourceAndPurchasedVariant() {
        UUID source=UUID.randomUUID(),variant=UUID.randomUUID(),actor=UUID.randomUUID();
        var request=new ReturnRequest("ORDER",source,variant,1,"REFUND",null,"Customer return");
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(source)))
            .thenReturn(List.of());
        assertThrows(NotFoundException.class,()->service.createReturn(actor,request));

        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(source)))
            .thenReturn(List.of(Map.of("status","CONFIRMED","payment_status","UNPAID")));
        assertThrows(ConflictException.class,()->service.createReturn(actor,request));

        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(source)))
            .thenReturn(List.of(Map.of("status","CONFIRMED","payment_status","PAID")));
        when(jdbc.query(anyString(),any(org.springframework.jdbc.core.RowMapper.class),eq(source),eq(variant)))
            .thenReturn(List.of());
        assertThrows(NotFoundException.class,()->service.createReturn(actor,request));
        verify(jdbc,never()).update(contains("insert into shop_return_requests"),any(Object[].class));
    }

    @Test void returnCannotExceedUnreturnedPurchasedQuantity() throws Exception {
        UUID source=UUID.randomUUID(),variant=UUID.randomUUID(),actor=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(source)))
            .thenReturn(List.of(Map.of("status","CONFIRMED","payment_status","PAID")));
        stubPurchasedItem(source,variant,2,Instant.now().minus(1,java.time.temporal.ChronoUnit.DAYS),30);
        when(jdbc.queryForObject(contains("coalesce(sum(quantity),0)"),eq(Integer.class),
            eq("ORDER"),eq(source),eq(variant))).thenReturn(2);
        var request=new ReturnRequest("ORDER",source,variant,1,"REFUND",null,"Customer return");

        assertThrows(ConflictException.class,()->service.createReturn(actor,request));

        verify(jdbc,never()).update(contains("insert into shop_return_requests"),any(Object[].class));
    }

    @Test void returnIsRejectedAfterTheConfiguredReturnWindowExpires() throws Exception {
        UUID source=UUID.randomUUID(),variant=UUID.randomUUID(),actor=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(source)))
            .thenReturn(List.of(Map.of("status","CONFIRMED","payment_status","PAID")));
        stubPurchasedItem(source,variant,2,Instant.now().minus(45,java.time.temporal.ChronoUnit.DAYS),30);
        when(jdbc.queryForObject(contains("coalesce(sum(quantity),0)"),eq(Integer.class),
            eq("ORDER"),eq(source),eq(variant))).thenReturn(0);
        var request=new ReturnRequest("ORDER",source,variant,1,"REFUND",null,"Customer return");

        assertThrows(ConflictException.class,()->service.createReturn(actor,request));

        verify(jdbc,never()).update(contains("insert into shop_return_requests"),any(Object[].class));
    }

    private void stubPurchasedItem(UUID source,UUID variant,int quantity,Instant purchasedAt,int returnWindowDays) throws Exception {
        when(jdbc.query(anyString(),any(org.springframework.jdbc.core.RowMapper.class),eq(source),eq(variant)))
            .thenAnswer(invocation->{
                var mapper=(org.springframework.jdbc.core.RowMapper<Object>)invocation.getArgument(1);
                var rs=mock(java.sql.ResultSet.class);
                when(rs.getInt("quantity")).thenReturn(quantity);
                when(rs.getLong("tax_paise")).thenReturn(100L*quantity);
                when(rs.getLong("unit_price_paise")).thenReturn(1000L);
                when(rs.getTimestamp("created_at")).thenReturn(java.sql.Timestamp.from(purchasedAt));
                when(rs.getObject("customer_user_id",UUID.class)).thenReturn(null);
                when(rs.getString("mobile")).thenReturn("9999999999");
                when(rs.getInt("return_window_days")).thenReturn(returnWindowDays);
                return List.of(mapper.mapRow(rs,0));
            });
    }
}
