package com.jnapanam.sportszone.pricing;

import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VenuePricingServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final VenuePricingService service=new VenuePricingService(jdbc);

    private VenuePricingService.PriceRuleInput sitePrice(BigDecimal value,VenuePriceCalculator.Adjustment adjustment){
        return new VenuePricingService.PriceRuleInput("Peak pricing",VenuePriceCalculator.Scope.SITE,null,
            adjustment,value,10,null,null,null,null,java.util.Set.of());
    }
    private VenuePricingService.TaxRuleInput siteTax(BigDecimal rate,LocalDate from,LocalDate to){
        return new VenuePricingService.TaxRuleInput("GST",VenuePriceCalculator.Scope.SITE,null,rate,false,from,to);
    }

    @Test void pricesAndTaxesReturnDatabaseRows(){
        when(jdbc.queryForList(contains("from venue_price_rules order by updated_at desc"))).thenReturn(List.of(Map.of("id","price")));
        when(jdbc.queryForList(contains("from venue_tax_rules order by updated_at desc"))).thenReturn(List.of(Map.of("id","tax")));
        assertEquals("price",service.prices().getFirst().get("id"));
        assertEquals("tax",service.taxes().getFirst().get("id"));
    }

    @Test void siteWidePriceRuleCannotSpecifyTarget(){
        var rule=new VenuePricingService.PriceRuleInput("Site",VenuePriceCalculator.Scope.SITE,"COURT",
            VenuePriceCalculator.Adjustment.ADD_AMOUNT,BigDecimal.TEN,1,null,null,null,null,null);
        assertThrows(BadRequestException.class,()->service.savePrice(null,rule));
        verifyNoInteractions(jdbc);
    }

    @Test void nonSitePriceRuleRequiresAnExistingScopedTarget(){
        var missing=new VenuePricingService.PriceRuleInput("Sport",VenuePriceCalculator.Scope.SPORT," ",
            VenuePriceCalculator.Adjustment.ADD_AMOUNT,BigDecimal.TEN,1,null,null,null,null,null);
        assertThrows(BadRequestException.class,()->service.savePrice(null,missing));
        var unknown=new VenuePricingService.PriceRuleInput("Sport",VenuePriceCalculator.Scope.SPORT,"UNKNOWN",
            VenuePriceCalculator.Adjustment.ADD_AMOUNT,BigDecimal.TEN,1,null,null,null,null,null);
        when(jdbc.queryForObject(contains("select exists(select 1 from sports"),eq(Boolean.class),eq("UNKNOWN"))).thenReturn(false);
        assertThrows(BadRequestException.class,()->service.savePrice(null,unknown));
    }

    @Test void priceRulesRejectReversedDatesAndOvernightWindows(){
        var dates=new VenuePricingService.PriceRuleInput("Bad dates",VenuePriceCalculator.Scope.SITE,null,
            VenuePriceCalculator.Adjustment.ADD_AMOUNT,BigDecimal.TEN,1,LocalDate.of(2026,7,2),LocalDate.of(2026,7,1),null,null,null);
        assertThrows(BadRequestException.class,()->service.savePrice(null,dates));
        var times=new VenuePricingService.PriceRuleInput("Bad times",VenuePriceCalculator.Scope.SITE,null,
            VenuePriceCalculator.Adjustment.ADD_AMOUNT,BigDecimal.TEN,1,null,null,LocalTime.of(20,0),LocalTime.of(8,0),null);
        assertThrows(BadRequestException.class,()->service.savePrice(null,times));
        verifyNoInteractions(jdbc);
    }

    @Test void priceRulesRejectNegativeAndOverOneHundredPercentAdjustments(){
        assertThrows(BadRequestException.class,()->service.savePrice(null,sitePrice(new BigDecimal("-1"),VenuePriceCalculator.Adjustment.ADD_AMOUNT)));
        assertThrows(BadRequestException.class,()->service.savePrice(null,sitePrice(new BigDecimal("100.01"),VenuePriceCalculator.Adjustment.DISCOUNT_PERCENT)));
        verifyNoInteractions(jdbc);
    }

    @Test void validSitePriceRuleIsInsertedAndExistingMissingRuleCannotBeUpdated(){
        when(jdbc.update(contains("insert into venue_price_rules"),any(Object[].class))).thenReturn(1);
        UUID created=service.savePrice(null,sitePrice(new BigDecimal("10"),VenuePriceCalculator.Adjustment.ADD_PERCENT));
        assertNotNull(created);
        UUID missing=UUID.randomUUID();
        when(jdbc.update(contains("update venue_price_rules"),any(Object[].class))).thenReturn(0);
        assertThrows(NotFoundException.class,()->service.savePrice(missing,sitePrice(new BigDecimal("10"),VenuePriceCalculator.Adjustment.ADD_AMOUNT)));
    }

    @Test void taxRulesRejectRatesOutsideSupportedRangeAndReversedDates(){
        assertThrows(BadRequestException.class,()->service.saveTax(null,siteTax(new BigDecimal("100.01"),null,null)));
        assertThrows(BadRequestException.class,()->service.saveTax(null,siteTax(new BigDecimal("18"),LocalDate.of(2026,8,2),LocalDate.of(2026,8,1))));
        verifyNoInteractions(jdbc);
    }

    @Test void overlappingActiveTaxRuleIsRejected(){
        UUID existingId=UUID.randomUUID();
        Map<String,Object> existing=Map.of("id",existingId,"effective_from",Date.valueOf("2026-01-01"),"effective_to",Date.valueOf("2026-12-31"));
        when(jdbc.queryForList(contains("from venue_tax_rules"),eq("SITE"),isNull())).thenReturn(List.of(existing));
        var newRule=siteTax(new BigDecimal("18"),LocalDate.of(2026,6,1),LocalDate.of(2027,1,1));
        assertThrows(ConflictException.class,()->service.saveTax(null,newRule));
        verify(jdbc,never()).update(contains("insert into venue_tax_rules"),any(Object[].class));
    }

    @Test void editingExistingTaxRuleDoesNotConflictWithItself(){
        UUID id=UUID.randomUUID();
        Map<String,Object> existing=Map.of("id",id.toString(),"effective_from",Date.valueOf("2026-01-01"),"effective_to",Date.valueOf("2026-12-31"));
        when(jdbc.queryForList(contains("from venue_tax_rules"),eq("SITE"),isNull())).thenReturn(List.of(existing));
        when(jdbc.update(contains("update venue_tax_rules"),any(Object[].class))).thenReturn(1);
        assertEquals(id,service.saveTax(id,siteTax(new BigDecimal("18"),LocalDate.of(2026,6,1),LocalDate.of(2026,7,1))));
    }

    @Test void deactivationAcceptsOnlyKnownRuleTablesAndRequiresAnExistingRule(){
        assertThrows(BadRequestException.class,()->service.deactivate("users",UUID.randomUUID()));
        UUID id=UUID.randomUUID();
        when(jdbc.update(contains("update venue_price_rules set active=false"),eq(id))).thenReturn(0);
        assertThrows(NotFoundException.class,()->service.deactivate("venue_price_rules",id));
    }

    @Test void quoteRejectsInvalidQuantityBeforeReadingSlotOrRules(){
        assertThrows(BadRequestException.class,()->service.quote(null,0));
        assertThrows(BadRequestException.class,()->service.quote(null,101));
        verifyNoInteractions(jdbc);
    }
}
