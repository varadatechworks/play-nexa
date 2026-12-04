package com.jnapanam.sportszone.commerce.service;

import static com.jnapanam.sportszone.commerce.dto.CommerceDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class CommerceServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final NotificationService notifications=mock(NotificationService.class);
    private final CommerceService service=new CommerceService(jdbc,notifications);

    private CheckoutRequest pickup(Long points) {
        return new CheckoutRequest("PICKUP","PAY_AT_PICKUP","Customer","9999999999",
            null,null,null,null,points);
    }

    private Map<String,Object> checkoutRow(int quantity,int stock,long price,double tax) {
        Map<String,Object> row=new HashMap<>();
        row.put("quantity",quantity);row.put("stock_quantity",stock);row.put("price_paise",price);
        row.put("tax_percent",tax);row.put("product_loyalty_percent",null);
        row.put("category_loyalty_percent",null);row.put("variant_id",UUID.randomUUID());
        row.put("product_id",UUID.randomUUID());row.put("sku","SKU-1");row.put("name","Racket");
        row.put("label","Standard");
        return row;
    }

    private ShopSettings settings(boolean enabled,boolean delivery,boolean payAtFacility) {
        return new ShopSettings(enabled,"Sports Shop","ಕ್ರೀಡಾ ಅಂಗಡಿ","Shop","ಅಂಗಡಿ",
            "Sports","ಕ್ರೀಡೆ",null,"#20360F","#6C765F","#D83A0B","#FBF7EF","#172014",
            30,100,delivery,500,payAtFacility,"+91 8296022107","shop@example.test");
    }

    @Test void publicProductsDoNotBindAnUntypedNullCategory() {
        when(jdbc.query(anyString(),any(RowMapper.class))).thenReturn(List.of());

        assertTrue(service.products(null).isEmpty());
        assertTrue(service.products("  ").isEmpty());

        verify(jdbc,times(2)).query(contains("order by p.name"),any(RowMapper.class));
        verify(jdbc,never()).query(anyString(),any(RowMapper.class),any());
    }

    @Test void categoryFilterIsTrimmedAndBoundOnlyWhenPresent() {
        when(jdbc.query(anyString(),any(RowMapper.class),any())).thenReturn(List.of());

        assertTrue(service.products("  EQUIPMENT  ").isEmpty());

        verify(jdbc).query(contains("upper(c.code)=upper(?)"),any(RowMapper.class),eq("EQUIPMENT"));
    }

    @Test void cartReturnsAnEmptyZeroTotalWhenNoItemsExist() {
        UUID user=UUID.randomUUID();
        when(jdbc.query(anyString(),any(RowMapper.class),eq(user))).thenReturn(List.of());

        Cart result=service.cart(user);

        assertTrue(result.items().isEmpty());
        assertEquals(0,result.subtotalPaise());
    }

    @Test void putCartRejectsMissingAndInsufficientStockBeforeWriting() {
        UUID user=UUID.randomUUID(),variant=UUID.randomUUID();
        when(jdbc.queryForObject(anyString(),eq(Integer.class),eq(variant))).thenReturn(null,1);

        assertThrows(IllegalArgumentException.class,()->service.putCart(user,new CartRequest(variant,1)));
        assertThrows(IllegalArgumentException.class,()->service.putCart(user,new CartRequest(variant,2)));

        verify(jdbc,never()).update(contains("insert into commerce_cart_items"),any(Object[].class));
    }

    @Test void putCartUpsertsWhenRequestedQuantityFitsCurrentStock() {
        UUID user=UUID.randomUUID(),variant=UUID.randomUUID();
        when(jdbc.queryForObject(anyString(),eq(Integer.class),eq(variant))).thenReturn(4);
        when(jdbc.query(anyString(),any(RowMapper.class),eq(user))).thenReturn(List.of());

        Cart result=service.putCart(user,new CartRequest(variant,3));

        assertTrue(result.items().isEmpty());
        verify(jdbc).update(contains("on conflict(user_id,variant_id)"),eq(user),eq(variant),eq(3));
    }

    @Test void checkoutRejectsInvalidFulfilmentPaymentAndIncompleteDeliveryBeforeDatabaseAccess() {
        UUID user=UUID.randomUUID();
        assertThrows(IllegalArgumentException.class,()->service.checkout(user,
            new CheckoutRequest("COURIER","PAY_AT_PICKUP","Customer","9999999999",null,null,null,null,0L)));
        assertThrows(IllegalArgumentException.class,()->service.checkout(user,
            new CheckoutRequest("PICKUP","RAZORPAY","Customer","9999999999",null,null,null,null,0L)));
        assertThrows(IllegalArgumentException.class,()->service.checkout(user,
            new CheckoutRequest("DELIVERY","PAY_AT_PICKUP","Customer","9999999999","Street",null,"Karnataka","560001",0L)));
        verifyNoInteractions(jdbc,notifications);
    }

    @Test void checkoutRejectsAnEmptyCartBeforeCreatingAnOrder() {
        UUID user=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_cart_items"),eq(user))).thenReturn(List.of());

        assertThrows(IllegalArgumentException.class,()->service.checkout(user,pickup(0L)));

        verify(jdbc,never()).update(contains("insert into commerce_orders"),any(Object[].class));
        verifyNoInteractions(notifications);
    }

    @Test void checkoutRejectsUnavailableShopDeliveryAndPayAtFacilityModes() {
        UUID user=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_cart_items"),eq(user))).thenReturn(List.of(checkoutRow(1,4,1000,0)));
        when(jdbc.query(contains("select * from commerce_shop_settings"),any(RowMapper.class)))
            .thenReturn(List.of(settings(false,true,true)),List.of(settings(true,false,true)),List.of(settings(true,true,false)));

        assertThrows(IllegalArgumentException.class,()->service.checkout(user,pickup(0L)));
        assertThrows(IllegalArgumentException.class,()->service.checkout(user,
            new CheckoutRequest("DELIVERY","PAY_AT_PICKUP","Customer","9999999999","Street","Bengaluru","Karnataka","560001",0L)));
        assertThrows(IllegalArgumentException.class,()->service.checkout(user,pickup(0L)));

        verify(jdbc,never()).update(contains("insert into commerce_orders"),any(Object[].class));
    }

    @Test void checkoutRejectsInsufficientStockAndExcessiveLoyaltyRedemption() {
        UUID user=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_cart_items"),eq(user)))
            .thenReturn(List.of(checkoutRow(3,2,1000,0)),List.of(checkoutRow(1,4,1000,0)));
        when(jdbc.query(contains("select * from commerce_shop_settings"),any(RowMapper.class)))
            .thenReturn(List.of(settings(true,true,true)));
        when(jdbc.queryForObject(contains("select coalesce((select points_balance"),eq(Long.class),eq(user)))
            .thenReturn(100L);

        assertThrows(IllegalArgumentException.class,()->service.checkout(user,pickup(0L)));
        assertThrows(IllegalArgumentException.class,()->service.checkout(user,pickup(4L)));

        verify(jdbc,never()).update(contains("insert into commerce_orders"),any(Object[].class));
    }

    @Test void cancellationRejectsMissingPaidAndIneligibleOrdersWithoutRestocking() {
        UUID user=UUID.randomUUID(),order=UUID.randomUUID();
        when(jdbc.queryForList(contains("for update"),any(Object[].class)))
            .thenReturn(List.of(),List.of(Map.of("status","CANCELLED","payment_status","PENDING","order_number","ORD-1")),
                List.of(Map.of("status","PLACED","payment_status","PAID","order_number","ORD-2")));

        assertThrows(NotFoundException.class,()->service.cancel(user,order,"Changed mind"));
        assertThrows(ConflictException.class,()->service.cancel(user,order,"Changed mind"));
        assertThrows(ConflictException.class,()->service.cancel(user,order,"Changed mind"));

        verify(jdbc,never()).update(contains("update commerce_variants set stock_quantity=stock_quantity+"),any(Object[].class));
        verifyNoInteractions(notifications);
    }

    @Test void cancellationRestoresStockAndLoyaltyAndNotifiesCustomer() {
        UUID user=UUID.randomUUID(),orderId=UUID.randomUUID(),variant=UUID.randomUUID();
        when(jdbc.queryForList(contains("for update"),any(Object[].class)))
            .thenReturn(List.of(Map.of("status","CONFIRMED","payment_status","PENDING","order_number","ORD-3")));
        when(jdbc.queryForObject(contains("coalesce(loyalty_points_used,0)"),eq(Long.class),eq(orderId),eq(user)))
            .thenReturn(25L);
        when(jdbc.update(anyString(),any(Object[].class))).thenReturn(1);
        when(jdbc.queryForList(contains("select variant_id,quantity from commerce_order_items"),eq(orderId)))
            .thenReturn(List.of(Map.of("variant_id",variant,"quantity",2)));
        Order expected=new Order(orderId,"ORD-3","CANCELLED","PICKUP","PAY_AT_PICKUP","PENDING",
            1000,0,0,1000,25,2500,0,"Customer","9999999999",null,null,null,null,Instant.now(),List.of());
        when(jdbc.queryForObject(eq("select * from commerce_orders where id=? and user_id=?"),
            any(RowMapper.class),eq(orderId),eq(user))).thenReturn(expected);

        Order result=service.cancel(user,orderId,"Changed mind");

        assertEquals(expected,result);
        verify(jdbc).update(contains("update loyalty_wallets set points_balance=points_balance+"),any(Object[].class));
        verify(jdbc).update(contains("update commerce_variants set stock_quantity=stock_quantity+"),any(Object[].class));
        verify(jdbc).update(contains("insert into commerce_stock_movements"),any(Object[].class));
        verify(jdbc).update(contains("transaction_type,points,description"),any(Object[].class));
        verify(notifications).lifecycle(user,"COMMERCE","Shop order cancelled","Order ORD-3 was cancelled.");
    }

    @Test void normalizedPayAtPickupCannotBypassDisabledFacilityPaymentSetting() {
        UUID user=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_cart_items"),eq(user)))
            .thenReturn(List.of(checkoutRow(1,4,1000,0)));
        when(jdbc.query(contains("select * from commerce_shop_settings"),any(RowMapper.class)))
            .thenReturn(List.of(settings(true,true,false)));

        assertThrows(IllegalArgumentException.class,()->service.checkout(user,
            new CheckoutRequest("PICKUP"," PAY_AT_PICKUP ","Customer","9999999999",null,null,null,null,0L)));

        verify(jdbc,never()).update(contains("insert into commerce_orders"),any(Object[].class));
    }
}
