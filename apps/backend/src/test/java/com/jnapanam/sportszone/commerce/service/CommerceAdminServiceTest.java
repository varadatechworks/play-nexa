package com.jnapanam.sportszone.commerce.service;

import com.jnapanam.sportszone.commerce.dto.CommerceDtos.*;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommerceAdminServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final CommerceService commerce=mock(CommerceService.class);
    private final NotificationService notifications=mock(NotificationService.class);
    private final CommerceAdminService service=new CommerceAdminService(jdbc,commerce,notifications);

    @Test void settingsDelegatesToCommerceService(){
        ShopSettings settings=new ShopSettings(true,"Arena Shop",null,null,null,null,null,null,
            "#112233","#223344","#334455","#445566","#556677",10,1,true,0,true,null,null);
        when(commerce.settings()).thenReturn(settings);
        assertSame(settings,service.settings());
    }

    @Test void categoryCreationNormalizesCodeAndDefaultsStatus(){
        var request=new CategoryRequest("food","Food",null,null,null,1,null,null);
        ArgumentCaptor<Object[]> args=ArgumentCaptor.forClass(Object[].class);
        UUID id=service.category(request);
        verify(jdbc).update(contains("insert into commerce_categories"),args.capture());
        assertEquals(id,args.getValue()[0]);
        assertEquals("FOOD",args.getValue()[1]);
        assertEquals("ACTIVE",args.getValue()[7]);
    }

    @Test void categoryUpdateRequiresExistingCategory(){
        when(jdbc.update(contains("update commerce_categories"),any(Object[].class))).thenReturn(0);
        var request=new CategoryRequest("food","Food",null,null,null,1,null,"ACTIVE");
        assertThrows(IllegalArgumentException.class,()->service.updateCategory(UUID.randomUUID(),request));
    }

    @Test void productCreationNormalizesSkuAndDefaultsDraftStatus(){
        var request=new ProductRequest(UUID.randomUUID(),"sku-1","Ball",null,null,null,null,5,null,null);
        ArgumentCaptor<Object[]> args=ArgumentCaptor.forClass(Object[].class);
        UUID id=service.product(request);
        verify(jdbc).update(contains("insert into commerce_products"),args.capture());
        assertEquals(id,args.getValue()[0]);
        assertEquals("SKU-1",args.getValue()[2]);
        assertEquals("DRAFT",args.getValue()[9]);
    }

    @Test void productAndVariantUpdatesRequireExistingRows(){
        when(jdbc.update(contains("update commerce_products"),any(Object[].class))).thenReturn(0);
        var product=new ProductRequest(UUID.randomUUID(),"SKU","Ball",null,null,null,null,5,"ACTIVE",null);
        assertThrows(IllegalArgumentException.class,()->service.updateProduct(UUID.randomUUID(),product));
        when(jdbc.update(contains("update commerce_variants"),any(Object[].class))).thenReturn(0);
        var variant=new VariantRequest("SKU-1","Size 5",1000,4,1,null);
        assertThrows(IllegalArgumentException.class,()->service.updateVariant(UUID.randomUUID(),variant));
    }

    @Test void variantCreationDefaultsToActiveAndUppercasesSku(){
        var request=new VariantRequest("size-5","Size 5",1000,4,1,null);
        ArgumentCaptor<Object[]> args=ArgumentCaptor.forClass(Object[].class);
        UUID productId=UUID.randomUUID();
        UUID id=service.variant(productId,request);
        verify(jdbc).update(contains("insert into commerce_variants"),args.capture());
        assertEquals(id,args.getValue()[0]);
        assertEquals(productId,args.getValue()[1]);
        assertEquals("SIZE-5",args.getValue()[2]);
        assertEquals("ACTIVE",args.getValue()[7]);
    }

    @Test void stockAdjustmentCannotMakeInventoryNegative(){
        UUID variant=UUID.randomUUID();
        when(jdbc.queryForObject(contains("stock_quantity+?>=0 returning stock_quantity"),eq(Integer.class),any(Object[].class))).thenReturn(null);
        assertThrows(IllegalArgumentException.class,()->service.stock(UUID.randomUUID(),variant,new StockRequest(-5,"DAMAGE")));
        verify(jdbc,never()).update(contains("insert into commerce_stock_movements"),any(Object[].class));
    }

    @Test void successfulStockAdjustmentWritesAnAuditMovement(){
        UUID variant=UUID.randomUUID(),actor=UUID.randomUUID();
        when(jdbc.queryForObject(contains("stock_quantity+?>=0 returning stock_quantity"),eq(Integer.class),any(Object[].class))).thenReturn(7);
        service.stock(actor,variant,new StockRequest(2,"RESTOCK"));
        verify(jdbc).update(contains("insert into commerce_stock_movements"),any(Object[].class));
    }

    @Test void unsupportedOrderStatusIsRejectedBeforeDatabaseAccess(){
        assertThrows(IllegalArgumentException.class,()->service.orderStatus(UUID.randomUUID(),UUID.randomUUID(),"UNKNOWN"));
        verifyNoInteractions(jdbc,notifications);
    }

    @Test void missingOrderCannotBeUpdated(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id))).thenReturn(List.of());
        assertThrows(NotFoundException.class,()->service.orderStatus(UUID.randomUUID(),id,"CONFIRMED"));
    }

    @Test void repeatingCurrentOrderStatusIsIdempotent(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("status","PACKED","payment_status","PAID","fulfilment_type","PICKUP")));
        assertDoesNotThrow(()->service.orderStatus(UUID.randomUUID(),id,"PACKED"));
        verify(jdbc,never()).update(contains("update commerce_orders set status"),any(Object[].class));
        verifyNoInteractions(notifications);
    }

    @Test void invalidOrderTransitionAndUnpaidDeliveryAreRejected(){
        UUID id=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("status","PLACED","payment_status","UNPAID","fulfilment_type","PICKUP")));
        assertThrows(ConflictException.class,()->service.orderStatus(UUID.randomUUID(),id,"PACKED"));
        when(jdbc.queryForList(contains("from commerce_orders where id=? for update"),eq(id)))
            .thenReturn(List.of(Map.of("status","PACKED","payment_status","UNPAID","fulfilment_type","DELIVERY")));
        assertThrows(ConflictException.class,()->service.orderStatus(UUID.randomUUID(),id,"SHIPPED"));
    }

    @Test void ordersReturnsAdminOrderRows(){
        when(jdbc.queryForList(contains("from commerce_orders o left join users u"))).thenReturn(List.of(Map.of("order_number","PX-1")));
        assertEquals("PX-1",service.orders().getFirst().get("order_number"));
    }
}
