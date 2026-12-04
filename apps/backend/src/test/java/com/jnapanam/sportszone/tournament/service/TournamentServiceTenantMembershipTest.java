package com.jnapanam.sportszone.tournament.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.catalog.model.Sport;
import com.jnapanam.sportszone.catalog.repository.FacilityRepository;
import com.jnapanam.sportszone.catalog.repository.SportRepository;
import com.jnapanam.sportszone.common.exception.ConflictException;
import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.common.exception.NotFoundException;
import com.jnapanam.sportszone.identity.model.Role;
import com.jnapanam.sportszone.identity.model.RoleName;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.identity.repository.RoleRepository;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.notification.service.NotificationService;
import com.jnapanam.sportszone.tenancy.TenantContext;
import com.jnapanam.sportszone.tenancy.TenantContextHolder;
import com.jnapanam.sportszone.tournament.dto.TournamentRequest;
import com.jnapanam.sportszone.tournament.dto.TeamRegistrationRequest;
import com.jnapanam.sportszone.tournament.dto.TournamentStatusRequest;
import com.jnapanam.sportszone.tournament.dto.FixtureResultRequest;
import com.jnapanam.sportszone.tournament.dto.FixtureScheduleRequest;
import com.jnapanam.sportszone.tournament.dto.OrganizerReviewRequest;
import com.jnapanam.sportszone.tournament.model.OrganizerApplication;
import com.jnapanam.sportszone.tournament.model.OrganizerStatus;
import com.jnapanam.sportszone.tournament.model.TeamStatus;
import com.jnapanam.sportszone.tournament.model.TournamentTeam;
import com.jnapanam.sportszone.tournament.model.TournamentTeamMember;
import com.jnapanam.sportszone.tournament.model.TournamentFixture;
import com.jnapanam.sportszone.tournament.model.Tournament;
import com.jnapanam.sportszone.tournament.model.TournamentFormat;
import com.jnapanam.sportszone.tournament.model.TournamentStatus;
import com.jnapanam.sportszone.tournament.repository.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class TournamentServiceTenantMembershipTest {
    private final OrganizerApplicationRepository applications = mock(OrganizerApplicationRepository.class);
    private final TournamentRepository tournaments = mock(TournamentRepository.class);
    private final TournamentTeamRepository teams = mock(TournamentTeamRepository.class);
    private final TournamentTeamMemberRepository members = mock(TournamentTeamMemberRepository.class);
    private final TournamentFixtureRepository fixtures = mock(TournamentFixtureRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final SportRepository sports = mock(SportRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    private final UUID tenantId = UUID.randomUUID();
    private final UUID organizerId = UUID.randomUUID();
    private final User organizer = mock(User.class);
    private final Sport sport = mock(Sport.class);
    private final Role globalOrganizerRole = mock(Role.class);
    private TournamentService service;

    @BeforeEach
    void setUp() {
        TenantContextHolder.clear();
        service = new TournamentService(applications, tournaments, teams, members, fixtures, users, roles,
                sports, facilities, notifications, jdbc, 15);
        when(users.findById(organizerId)).thenReturn(Optional.of(organizer));
        when(organizer.getId()).thenReturn(organizerId);
        when(organizer.getFullName()).thenReturn("Organizer");
        when(organizer.isActive()).thenReturn(true);
        when(sport.getCode()).thenReturn("BADMINTON");
        when(sports.findByCodeIgnoreCase("BADMINTON")).thenReturn(Optional.of(sport));
        when(tournaments.existsByCodeIgnoreCase("CUP-2026")).thenReturn(false);
        when(tournaments.save(any(Tournament.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(teams.countByTournamentIdAndStatus(any(UUID.class), eq(TeamStatus.REGISTERED))).thenReturn(0L);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    void activeTenantOrganizerMembershipCanCreateTournamentWithoutGlobalOrganizerRole() {
        TenantContextHolder.set(new TenantContext(tenantId, "arena-one", "Arena One", "CUSTOMER_HOSTED"));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(1);

        var created = service.createByOrganizer(organizerId, request());

        assertThat(created.id()).isNotNull();
        assertThat(created.organizerName()).isEqualTo("Organizer");
        verify(applications, never()).existsByUserIdAndStatus(organizerId,
                com.jnapanam.sportszone.tournament.model.OrganizerStatus.APPROVED);
    }

    @Test
    void inactiveTenantOrganizerCannotCreateTournament() {
        TenantContextHolder.set(new TenantContext(tenantId, "arena-one", "Arena One", "CUSTOMER_HOSTED"));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(1);
        when(organizer.isActive()).thenReturn(false);

        assertThrows(ConflictException.class, () -> service.createByOrganizer(organizerId, request()));
        verify(tournaments, never()).save(any(Tournament.class));
    }

    @Test
    void globalOrganizerRoleAndApprovalCannotBypassMissingTenantMembership() {
        TenantContextHolder.set(new TenantContext(tenantId, "arena-one", "Arena One", "CUSTOMER_HOSTED"));
        when(globalOrganizerRole.getName()).thenReturn(RoleName.ORGANIZER);
        when(organizer.getRoles()).thenReturn(Set.of(globalOrganizerRole));
        when(applications.existsByUserIdAndStatus(organizerId,
                com.jnapanam.sportszone.tournament.model.OrganizerStatus.APPROVED)).thenReturn(true);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);

        assertThrows(ConflictException.class, () -> service.createByOrganizer(organizerId, request()));

        verify(applications, never()).existsByUserIdAndStatus(organizerId,
                com.jnapanam.sportszone.tournament.model.OrganizerStatus.APPROVED);
        verifyNoInteractions(tournaments, sports);
    }

    @Test
    void approvingOrganizerApplicationCreatesTenantMembershipInsteadOfGlobalRole() {
        TenantContextHolder.set(new TenantContext(tenantId, "arena-one", "Arena One", "CUSTOMER_HOSTED"));
        UUID applicationId = UUID.randomUUID();
        OrganizerApplication application = mock(OrganizerApplication.class);
        when(applications.findById(applicationId)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(OrganizerStatus.PENDING);
        when(application.getUser()).thenReturn(organizer);

        service.review(applicationId, new OrganizerReviewRequest(OrganizerStatus.APPROVED, "Verified"));

        verify(jdbc).update(contains("insert into playnexa_tenant_memberships"), any(Object[].class));
        verify(roles, never()).findByName(RoleName.ORGANIZER);
        verify(organizer, never()).getRoles();
        verify(notifications).lifecycle(organizerId, "ORGANIZER_APPROVED", "Organizer access approved",
                "Your organizer application has been approved. You can now create and manage tournaments.");
    }


    @Test
    void pendingStatusCannotBeUsedAsAnOrganizerReviewDecision() {
        assertThrows(com.jnapanam.sportszone.common.exception.BadRequestException.class,
                () -> service.review(UUID.randomUUID(),
                        new OrganizerReviewRequest(OrganizerStatus.PENDING, "Not a decision")));
        verifyNoInteractions(applications, jdbc, notifications);
    }

    @Test
    void nullTenantMembershipCountDoesNotGrantOrganizerAccess() {
        TenantContextHolder.set(new TenantContext(tenantId, "arena-one", "Arena One", "CUSTOMER_HOSTED"));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(null);

        assertThrows(ConflictException.class, () -> service.createByOrganizer(organizerId, request()));

        verify(tournaments, never()).save(any(Tournament.class));
    }

    @Test
    void rejectingOrganizerApplicationRevokesOnlyTenantOrganizerMembership() {
        TenantContextHolder.set(new TenantContext(tenantId, "arena-one", "Arena One", "CUSTOMER_HOSTED"));
        UUID applicationId = UUID.randomUUID();
        OrganizerApplication application = mock(OrganizerApplication.class);
        when(applications.findById(applicationId)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(OrganizerStatus.PENDING);
        when(application.getUser()).thenReturn(organizer);

        service.review(applicationId, new OrganizerReviewRequest(OrganizerStatus.REJECTED, "Insufficient details"));

        verify(jdbc).update(contains("membership_status='REVOKED'"), eq(tenantId), eq(organizerId));
        verify(roles, never()).findByName(RoleName.ORGANIZER);
        verify(notifications).lifecycle(organizerId, "ORGANIZER_REJECTED", "Organizer application reviewed",
                "Your organizer application was not approved. Insufficient details");
    }

    @Test
    void repeatedReviewOfAnAlreadyReviewedApplicationIsRejected() {
        UUID applicationId = UUID.randomUUID();
        OrganizerApplication application = mock(OrganizerApplication.class);
        when(applications.findById(applicationId)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(OrganizerStatus.APPROVED);

        assertThrows(ConflictException.class, () -> service.review(applicationId,
                new OrganizerReviewRequest(OrganizerStatus.REJECTED, "Second review")));
        verifyNoInteractions(jdbc, notifications);
    }

    @Test
    void missingOrganizerApplicationReturnsNotFound() {
        UUID applicationId = UUID.randomUUID();
        when(applications.findById(applicationId)).thenReturn(Optional.empty());

        assertThrows(com.jnapanam.sportszone.common.exception.NotFoundException.class,
                () -> service.review(applicationId,
                        new OrganizerReviewRequest(OrganizerStatus.APPROVED, "Verified")));
        verifyNoInteractions(jdbc, notifications);
    }

    private TournamentRequest request() {
        return new TournamentRequest("CUP-2026", "PlayNexa Cup", null, "BADMINTON", organizerId,
                TournamentFormat.LEAGUE, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7), 2, 8, BigDecimal.ZERO);
    }

    @Test
    void duplicateTournamentCodeIsRejectedBeforeLoadingOrganizerOrSport() {
        when(tournaments.existsByCodeIgnoreCase("CUP-2026")).thenReturn(true);

        assertThrows(ConflictException.class, () -> service.create(request()));

        verifyNoInteractions(users, sports);
        verify(tournaments, never()).save(any(Tournament.class));
    }

    @Test
    void invalidTournamentDateSequenceIsRejectedBeforeRepositoryAccess() {
        TournamentRequest invalid = new TournamentRequest("CUP-2026", "PlayNexa Cup", null, "BADMINTON",
                organizerId, TournamentFormat.LEAGUE, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7), 2, 8, BigDecimal.ZERO);

        assertThrows(BadRequestException.class, () -> service.create(invalid));

        verifyNoInteractions(tournaments, users, sports);
    }

    @Test
    void updateCannotReduceMaximumTeamsBelowAlreadyRegisteredCount() {
        UUID tournamentId = UUID.randomUUID();
        Tournament existing = mock(Tournament.class);
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(existing));
        when(existing.getId()).thenReturn(tournamentId);
        when(existing.getCode()).thenReturn("CUP-2026");
        when(applications.existsByUserIdAndStatus(organizerId, OrganizerStatus.APPROVED)).thenReturn(true);
        when(teams.countByTournamentIdAndStatus(tournamentId, TeamStatus.REGISTERED)).thenReturn(9L);

        assertThrows(BadRequestException.class, () -> service.update(tournamentId, request()));

        verify(existing, never()).update(any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), any());
        verify(tournaments, never()).save(any(Tournament.class));
    }

    @Test
    void organizerCannotChangeTournamentStatusOwnedByAnotherUser() {
        UUID tournamentId = UUID.randomUUID();
        UUID otherOrganizerId = UUID.randomUUID();
        Tournament existing = mock(Tournament.class);
        User owner = mock(User.class);
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(existing));
        when(existing.getOrganizer()).thenReturn(owner);
        when(owner.getId()).thenReturn(otherOrganizerId);

        assertThrows(NotFoundException.class, () -> service.statusByOrganizer(organizerId, tournamentId,
                new TournamentStatusRequest(TournamentStatus.PUBLISHED)));

        verify(existing, never()).status(any(TournamentStatus.class));
    }

    @Test
    void fixtureGenerationRequiresAtLeastTwoRegisteredTeams() {
        UUID tournamentId = UUID.randomUUID();
        Tournament existing = mock(Tournament.class);
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(existing));
        when(fixtures.existsByTournamentId(tournamentId)).thenReturn(false);
        when(teams.findByTournamentIdAndStatusOrderByRegisteredAtAsc(tournamentId, TeamStatus.REGISTERED))
                .thenReturn(java.util.List.of());

        assertThrows(ConflictException.class, () -> service.generate(tournamentId));

        verify(fixtures, never()).save(any());
        verify(existing, never()).status(any(TournamentStatus.class));
    }

    private Tournament registrationTournament(UUID id,TournamentStatus status,int teamSize,int maxTeams,BigDecimal fee) {
        Tournament tournament=new Tournament("REG-"+id.toString().substring(0,8),"Registration Cup",null,sport,organizer,
            TournamentFormat.LEAGUE,LocalDate.now().minusDays(1),LocalDate.now().plusDays(1),
            LocalDate.now().plusDays(2),LocalDate.now().plusDays(3),teamSize,maxTeams,fee);
        tournament.status(status);
        return tournament;
    }

    private TeamRegistrationRequest registrationRequest() {
        return new TeamRegistrationRequest("Falcons",List.of(
            new TeamRegistrationRequest.MemberRequest("Player One","one@example.test","9999999991"),
            new TeamRegistrationRequest.MemberRequest("Player Two","two@example.test","9999999992")));
    }

    private void stubRegistration(Tournament tournament,UUID tournamentId,UUID captainId) {
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(tournament));
        List<TeamStatus> active=List.of(TeamStatus.REGISTERED,TeamStatus.PENDING_PAYMENT);
        when(teams.countByTournamentIdAndStatusIn(tournamentId,active)).thenReturn(0L);
        when(teams.existsByTournamentIdAndNameIgnoreCaseAndStatusIn(tournamentId,"Falcons",active)).thenReturn(false);
        when(teams.existsByTournamentIdAndCaptainIdAndStatusIn(tournamentId,captainId,active)).thenReturn(false);
        User captain=mock(User.class);
        when(captain.getId()).thenReturn(captainId);
        when(captain.getFullName()).thenReturn("Captain");
        when(users.findById(captainId)).thenReturn(Optional.of(captain));
        when(teams.save(any(TournamentTeam.class))).thenAnswer(invocation->invocation.getArgument(0));
        when(members.save(any(TournamentTeamMember.class))).thenAnswer(invocation->invocation.getArgument(0));
        when(members.findByTeamIdOrderByCreatedAtAsc(any(UUID.class))).thenReturn(List.of());
    }

    @Test void teamRegistrationRequiresOpenStatusAndCurrentRegistrationWindow() {
        UUID tournamentId=UUID.randomUUID(),captainId=UUID.randomUUID();
        Tournament published=registrationTournament(tournamentId,TournamentStatus.PUBLISHED,2,8,BigDecimal.ZERO);
        stubRegistration(published,tournamentId,captainId);
        assertThrows(ConflictException.class,()->service.register(captainId,tournamentId,registrationRequest()));

        Tournament notYetOpen=new Tournament("FUTURE-"+tournamentId.toString().substring(0,6),"Future Cup",null,sport,organizer,
            TournamentFormat.LEAGUE,LocalDate.now().plusDays(1),LocalDate.now().plusDays(2),
            LocalDate.now().plusDays(3),LocalDate.now().plusDays(4),2,8,BigDecimal.ZERO);
        notYetOpen.status(TournamentStatus.REGISTRATION_OPEN);
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(notYetOpen));
        assertThrows(ConflictException.class,()->service.register(captainId,tournamentId,registrationRequest()));
        verify(teams,never()).save(any(TournamentTeam.class));
    }

    @Test void teamRegistrationRequiresExactRosterSizeAndAvailableCapacity() {
        UUID tournamentId=UUID.randomUUID(),captainId=UUID.randomUUID();
        Tournament wrongRoster=registrationTournament(tournamentId,TournamentStatus.REGISTRATION_OPEN,3,8,BigDecimal.ZERO);
        stubRegistration(wrongRoster,tournamentId,captainId);
        assertThrows(BadRequestException.class,()->service.register(captainId,tournamentId,registrationRequest()));

        Tournament full=registrationTournament(tournamentId,TournamentStatus.REGISTRATION_OPEN,2,1,BigDecimal.ZERO);
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(full));
        when(teams.countByTournamentIdAndStatusIn(tournamentId,List.of(TeamStatus.REGISTERED,TeamStatus.PENDING_PAYMENT)))
            .thenReturn(1L);
        assertThrows(ConflictException.class,()->service.register(captainId,tournamentId,registrationRequest()));
        verify(teams,never()).save(any(TournamentTeam.class));
    }

    @Test void teamNameAndCaptainCannotBeRegisteredTwice() {
        UUID tournamentId=UUID.randomUUID(),captainId=UUID.randomUUID();
        Tournament tournament=registrationTournament(tournamentId,TournamentStatus.REGISTRATION_OPEN,2,8,BigDecimal.ZERO);
        stubRegistration(tournament,tournamentId,captainId);
        List<TeamStatus> active=List.of(TeamStatus.REGISTERED,TeamStatus.PENDING_PAYMENT);
        when(teams.existsByTournamentIdAndNameIgnoreCaseAndStatusIn(tournamentId,"Falcons",active)).thenReturn(true);
        assertThrows(ConflictException.class,()->service.register(captainId,tournamentId,registrationRequest()));

        when(teams.existsByTournamentIdAndNameIgnoreCaseAndStatusIn(tournamentId,"Falcons",active)).thenReturn(false);
        when(teams.existsByTournamentIdAndCaptainIdAndStatusIn(tournamentId,captainId,active)).thenReturn(true);
        assertThrows(ConflictException.class,()->service.register(captainId,tournamentId,registrationRequest()));
        verify(teams,never()).save(any(TournamentTeam.class));
    }

    @Test void freeAndPaidTournamentRegistrationsCreateCorrectPaymentStatesAndMembers() {
        UUID tournamentId=UUID.randomUUID(),captainId=UUID.randomUUID();
        Tournament free=registrationTournament(tournamentId,TournamentStatus.REGISTRATION_OPEN,2,8,BigDecimal.ZERO);
        stubRegistration(free,tournamentId,captainId);
        var freeTeam=service.register(captainId,tournamentId,registrationRequest());
        assertThat(freeTeam.status()).isEqualTo(TeamStatus.REGISTERED);
        assertThat(freeTeam.paymentExpiresAt()).isNull();
        verify(members,times(2)).save(any(TournamentTeamMember.class));

        UUID paidTournamentId=UUID.randomUUID();
        Tournament paid=registrationTournament(paidTournamentId,TournamentStatus.REGISTRATION_OPEN,2,8,new BigDecimal("250.00"));
        stubRegistration(paid,paidTournamentId,captainId);
        var paidTeam=service.register(captainId,paidTournamentId,registrationRequest());
        assertThat(paidTeam.status()).isEqualTo(TeamStatus.PENDING_PAYMENT);
        assertThat(paidTeam.paymentExpiresAt()).isNotNull();
        verify(teams,times(2)).save(any(TournamentTeam.class));
    }

    private Tournament fixtureTournament(TournamentFormat format) {
        return new Tournament("FIX-"+UUID.randomUUID().toString().substring(0,8),"Fixture Cup",null,sport,organizer,
            format,LocalDate.now().minusDays(1),LocalDate.now().plusDays(1),
            LocalDate.now().plusDays(2),LocalDate.now().plusDays(3),2,8,BigDecimal.ZERO);
    }

    private TournamentTeam fixtureTeam(Tournament tournament,String name) {
        User captain=mock(User.class);
        when(captain.getId()).thenReturn(UUID.randomUUID());
        when(captain.getFullName()).thenReturn(name+" Captain");
        return new TournamentTeam(tournament,captain,name,false,null);
    }

    @Test void oddSingleEliminationFieldCreatesOneByeFixtureAndClosesRegistration() {
        UUID tournamentId=UUID.randomUUID();
        Tournament tournament=fixtureTournament(TournamentFormat.SINGLE_ELIMINATION);
        List<TournamentTeam> registered=List.of(fixtureTeam(tournament,"Falcons"),
            fixtureTeam(tournament,"Tigers"),fixtureTeam(tournament,"Eagles"));
        List<TournamentFixture> saved=new ArrayList<>();
        when(tournaments.findById(tournamentId)).thenReturn(Optional.of(tournament));
        when(fixtures.existsByTournamentId(tournamentId)).thenReturn(false);
        when(teams.findByTournamentIdAndStatusOrderByRegisteredAtAsc(tournamentId,TeamStatus.REGISTERED))
            .thenReturn(registered);
        when(fixtures.save(any(TournamentFixture.class))).thenAnswer(invocation->{
            TournamentFixture fixture=invocation.getArgument(0);saved.add(fixture);return fixture;
        });
        when(fixtures.findByTournamentIdOrderByRoundNumberAscMatchNumberAsc(tournamentId))
            .thenAnswer(invocation->saved);

        var result=service.generate(tournamentId);

        assertThat(result).hasSize(2);
        assertThat(saved.stream().filter(f->f.getAwayTeam()==null)).hasSize(1);
        assertThat(tournament.getStatus()).isEqualTo(TournamentStatus.REGISTRATION_CLOSED);
    }

    @Test void leagueFixtureAllowsDrawAndCompletesWithoutSelectingAWinner() {
        Tournament tournament=fixtureTournament(TournamentFormat.LEAGUE);
        TournamentTeam home=fixtureTeam(tournament,"Falcons"),away=fixtureTeam(tournament,"Tigers");
        TournamentFixture fixture=new TournamentFixture(tournament,1,1,home,away);
        when(fixtures.findById(fixture.getId())).thenReturn(Optional.of(fixture));

        var result=service.result(fixture.getId(),new FixtureResultRequest(2,2));

        assertThat(result.status()).isEqualTo(com.jnapanam.sportszone.tournament.model.FixtureStatus.COMPLETED);
        assertThat(result.winner()).isNull();
        assertThat(result.homeScore()).isEqualTo(2);
        assertThat(result.awayScore()).isEqualTo(2);
    }

    @Test void eliminationFixtureRejectsDrawBeforePersistingResult() {
        Tournament tournament=fixtureTournament(TournamentFormat.SINGLE_ELIMINATION);
        TournamentTeam home=fixtureTeam(tournament,"Falcons"),away=fixtureTeam(tournament,"Tigers");
        TournamentFixture fixture=spy(new TournamentFixture(tournament,1,1,home,away));
        when(fixtures.findById(fixture.getId())).thenReturn(Optional.of(fixture));

        assertThrows(BadRequestException.class,
            ()->service.result(fixture.getId(),new FixtureResultRequest(1,1)));

        verify(fixture,never()).result(anyInt(),anyInt());
    }

    @Test void byeFixtureRejectsResultWithAConflictInsteadOfAnUnexpectedServerError() {
        Tournament tournament=fixtureTournament(TournamentFormat.SINGLE_ELIMINATION);
        TournamentTeam home=fixtureTeam(tournament,"Falcons");
        TournamentFixture fixture=spy(new TournamentFixture(tournament,1,1,home,null));
        when(fixtures.findById(fixture.getId())).thenReturn(Optional.of(fixture));

        assertThrows(ConflictException.class,
            ()->service.result(fixture.getId(),new FixtureResultRequest(3,0)));

        verify(fixture,never()).result(anyInt(),anyInt());
    }

    @Test void schedulingRejectsAnUnknownFacilityBeforeChangingFixture() {
        Tournament tournament=fixtureTournament(TournamentFormat.LEAGUE);
        TournamentFixture fixture=spy(new TournamentFixture(tournament,1,1,
            fixtureTeam(tournament,"Falcons"),fixtureTeam(tournament,"Tigers")));
        UUID facilityId=UUID.randomUUID();
        when(fixtures.findById(fixture.getId())).thenReturn(Optional.of(fixture));
        when(facilities.findById(facilityId)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class,
            ()->service.schedule(fixture.getId(),new FixtureScheduleRequest(facilityId,Instant.now().plusSeconds(3600))));

        verify(fixture,never()).schedule(any(),any());
    }
}
