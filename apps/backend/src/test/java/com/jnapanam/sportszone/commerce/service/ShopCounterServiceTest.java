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
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("status","CONFIRMED","payment_method","PAY_AT_PICKUP","payment_status","PAID")));
        assertEquals("PAID",service.collectOrderPayment(UUID.randomUUID(),id,new CounterPaymentRequest("CASH",null)).get("payment_status"));
        verify(jdbc,never()).update(startsWith("update commerce_orders set payment_status"),any());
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
}
