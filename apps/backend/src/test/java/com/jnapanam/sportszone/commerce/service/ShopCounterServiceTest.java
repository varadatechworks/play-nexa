package com.jnapanam.sportszone.commerce.service;

import com.jnapanam.sportszone.commerce.dto.ShopCounterDtos.*;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.notification.service.NotificationService;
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
}
