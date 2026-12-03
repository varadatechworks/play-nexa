package com.jnapanam.sportszone.notification.service;

import com.jnapanam.sportszone.identity.model.Role;
import com.jnapanam.sportszone.identity.model.RoleName;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.notification.model.Notification;
import com.jnapanam.sportszone.notification.model.NotificationChannel;
import com.jnapanam.sportszone.notification.provider.NotificationProvider;
import com.jnapanam.sportszone.notification.provider.NotificationProviderRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DailyBookingDigestJobTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final UserRepository users=mock(UserRepository.class);
    private final NotificationProviderRegistry providers=mock(NotificationProviderRegistry.class);

    private Role role(RoleName name){Role role=mock(Role.class);when(role.getName()).thenReturn(name);return role;}
    private User user(UUID id,boolean active,String email,RoleName... roles){
        User user=mock(User.class);when(user.getId()).thenReturn(id);when(user.isActive()).thenReturn(active);
        when(user.getEmail()).thenReturn(email);
        Set<Role> values=java.util.Arrays.stream(roles).map(this::role).collect(java.util.stream.Collectors.toSet());
        when(user.getRoles()).thenReturn(values);return user;
    }

    @Test void disabledDigestDoesNotQueueOrDeliver(){
        var job=new DailyBookingDigestJob(jdbc,users,providers,false);
        job.nightly();job.retryAndCatchUp();
        verifyNoInteractions(jdbc,users,providers);
    }

    @Test void queueIncludesOnlyActiveAdministratorsAndOperatorsWithEmail(){
        UUID adminId=UUID.randomUUID(),customerId=UUID.randomUUID(),inactiveId=UUID.randomUUID(),blankEmailId=UUID.randomUUID();
        List<User> recipients=List.of(
            user(adminId,true,"admin@example.com",RoleName.ADMIN),
            user(customerId,true,"customer@example.com",RoleName.CUSTOMER),
            user(inactiveId,false,"ops@example.com",RoleName.OPERATIONS),
            user(blankEmailId,true,"  ",RoleName.SUPER_ADMIN));
        when(users.findAll()).thenReturn(recipients);
        var job=new DailyBookingDigestJob(jdbc,users,providers,true);
        LocalDate date=LocalDate.of(2026,12,4);
        job.queue(date);
        verify(jdbc,times(1)).update(contains("insert into daily_booking_digest_deliveries"),eq(date),eq(adminId));
        verify(jdbc,never()).update(contains("insert into daily_booking_digest_deliveries"),eq(date),eq(customerId));
        verify(jdbc,never()).update(contains("insert into daily_booking_digest_deliveries"),eq(date),eq(inactiveId));
        verify(jdbc,never()).update(contains("insert into daily_booking_digest_deliveries"),eq(date),eq(blankEmailId));
    }

    @Test void deliveryStopsWhenAtomicClaimWasNotAcquired(){
        UUID recipient=UUID.randomUUID();LocalDate date=LocalDate.of(2026,12,4);
        when(jdbc.update(contains("set status='SENDING'"),eq(date),eq(recipient))).thenReturn(0);
        var job=new DailyBookingDigestJob(jdbc,users,providers,true);
        job.deliver(date,recipient);
        verifyNoInteractions(users,providers);
    }

    @Test void deliverySkipsRecipientWhoIsNoLongerEligible(){
        UUID recipient=UUID.randomUUID();LocalDate date=LocalDate.of(2026,12,4);
        when(jdbc.update(contains("set status='SENDING'"),eq(date),eq(recipient))).thenReturn(1);
        when(users.findById(recipient)).thenReturn(Optional.empty());
        var job=new DailyBookingDigestJob(jdbc,users,providers,true);
        job.deliver(date,recipient);
        verify(jdbc).update(contains("set status='SKIPPED'"),eq(date),eq(recipient));
        verifyNoInteractions(providers);
    }

    @Test void successfulAdminDeliveryRecordsProviderReference(){
        UUID recipient=UUID.randomUUID();LocalDate date=LocalDate.of(2026,12,4);
        User admin=user(recipient,true,"admin@example.com",RoleName.SUPER_ADMIN);
        NotificationProvider provider=mock(NotificationProvider.class);
        when(jdbc.update(contains("set status='SENDING'"),eq(date),eq(recipient))).thenReturn(1);
        when(users.findById(recipient)).thenReturn(Optional.of(admin));
        when(jdbc.query(anyString(),any(RowMapper.class))).thenReturn(List.of());
        when(providers.provider(NotificationChannel.EMAIL)).thenReturn(provider);
        when(provider.send(any(Notification.class))).thenReturn("smtp-accepted-1");
        var job=new DailyBookingDigestJob(jdbc,users,providers,true);
        job.deliver(date,recipient);
        verify(jdbc).update(contains("set status='SENT'"),eq("smtp-accepted-1"),eq(date),eq(recipient));
        verify(provider).send(argThat(n->n.getCategory().equals("DAILY_BOOKING_DIGEST")&&n.getHtmlMessage()!=null));
    }

    @Test void providerFailureSchedulesRetryAndStoresOnlyFailureType(){
        UUID recipient=UUID.randomUUID();LocalDate date=LocalDate.of(2026,12,4);
        User admin=user(recipient,true,"admin@example.com",RoleName.ADMIN);
        NotificationProvider provider=mock(NotificationProvider.class);
        when(jdbc.update(contains("set status='SENDING'"),eq(date),eq(recipient))).thenReturn(1);
        when(users.findById(recipient)).thenReturn(Optional.of(admin));
        when(jdbc.query(anyString(),any(RowMapper.class))).thenReturn(List.of());
        when(providers.provider(NotificationChannel.EMAIL)).thenReturn(provider);
        when(provider.send(any(Notification.class))).thenThrow(new IllegalStateException("smtp secret should not be persisted"));
        var job=new DailyBookingDigestJob(jdbc,users,providers,true);
        job.deliver(date,recipient);
        verify(jdbc).update(contains("set status='FAILED'"),eq("IllegalStateException"),eq(date),eq(recipient));
    }

    @Test void operatorDigestQueriesOnlyAssignedFacilities(){
        UUID recipient=UUID.randomUUID();LocalDate date=LocalDate.of(2026,12,4);
        User operator=user(recipient,true,"operator@example.com",RoleName.OPERATIONS);
        NotificationProvider provider=mock(NotificationProvider.class);
        when(jdbc.update(contains("set status='SENDING'"),eq(date),eq(recipient))).thenReturn(1);
        when(users.findById(recipient)).thenReturn(Optional.of(operator));
        when(jdbc.query(contains("join operator_facility_assignments"),any(RowMapper.class),eq(recipient))).thenReturn(List.of());
        when(providers.provider(NotificationChannel.EMAIL)).thenReturn(provider);
        when(provider.send(any(Notification.class))).thenReturn("smtp-accepted-2");
        var job=new DailyBookingDigestJob(jdbc,users,providers,true);
        job.deliver(date,recipient);
        verify(jdbc).query(contains("join operator_facility_assignments"),any(RowMapper.class),eq(recipient));
        verify(jdbc).update(contains("set status='SENT'"),eq("smtp-accepted-2"),eq(date),eq(recipient));
    }
}
