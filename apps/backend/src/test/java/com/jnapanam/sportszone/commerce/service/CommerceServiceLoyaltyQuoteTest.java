package com.jnapanam.sportszone.commerce.service;

import static com.jnapanam.sportszone.commerce.dto.CommerceDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.notification.service.NotificationService;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class CommerceServiceLoyaltyQuoteTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final CommerceService service=new CommerceService(jdbc,mock(NotificationService.class));

    private ShopSettings settings() {
        return new ShopSettings(true,"Sports Shop","ಕ್ರೀಡಾ ಅಂಗಡಿ","Shop","ಅಂಗಡಿ",
            "Sports","ಕ್ರೀಡೆ",null,"#20360F","#6C765F","#D83A0B","#FBF7EF","#172014",
            25,100,false,0,true,"+91 8296022107","shop@example.test");
    }

    private Map<String,Object> line(long price,int quantity,Double productPercent,Double categoryPercent) {
        Map<String,Object> row=new HashMap<>();
        row.put("price_paise",price);row.put("quantity",quantity);
        row.put("product_loyalty_percent",productPercent);
        row.put("category_loyalty_percent",categoryPercent);
        return row;
    }

    @Test void loyaltyQuoteUsesProductThenCategoryThenShopCapsAndFloorsWholePoints() {
        UUID user=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_cart_items"),eq(user))).thenReturn(List.of(
            line(1000,1,10.0,50.0),
            line(2000,1,null,20.0),
            line(1000,1,null,null)));
        when(jdbc.query(anyString(),any(RowMapper.class))).thenReturn(List.of(settings()));
        when(jdbc.queryForObject(contains("select coalesce((select points_balance"),eq(Long.class),eq(user)))
            .thenReturn(10L);

        LoyaltyQuote quote=service.loyaltyQuote(user);

        assertEquals(10L,quote.balancePoints());
        assertEquals(7L,quote.maximumRedeemablePoints());
        assertEquals(100L,quote.pointValuePaise());
        assertEquals(700L,quote.maximumDiscountPaise());
    }

    @Test void missingWalletIsTreatedAsZeroBalanceWithoutLosingCartQuote() {
        UUID user=UUID.randomUUID();
        when(jdbc.queryForList(contains("from commerce_cart_items"),eq(user)))
            .thenReturn(List.of(line(2000,1,25.0,null)));
        when(jdbc.query(anyString(),any(RowMapper.class))).thenReturn(List.of(settings()));
        when(jdbc.queryForObject(contains("select coalesce((select points_balance"),eq(Long.class),eq(user)))
            .thenReturn(null);

        LoyaltyQuote quote=service.loyaltyQuote(user);

        assertEquals(0L,quote.balancePoints());
        assertEquals(0L,quote.maximumRedeemablePoints());
        assertEquals(0L,quote.maximumDiscountPaise());
    }

    @Test void settingsInitializesTheSingletonDefaultsWhenNoRowExists() {
        when(jdbc.query(anyString(),any(RowMapper.class))).thenReturn(List.of(),List.of(settings()));
        when(jdbc.update(contains("insert into commerce_shop_settings"),any(Object[].class))).thenReturn(1);

        ShopSettings result=service.settings();

        assertEquals(settings(),result);
        verify(jdbc).update(contains("on conflict(singleton_id) do nothing"),any(Object[].class));
        verify(jdbc,times(2)).query(contains("select * from commerce_shop_settings"),any(RowMapper.class));
    }
}
