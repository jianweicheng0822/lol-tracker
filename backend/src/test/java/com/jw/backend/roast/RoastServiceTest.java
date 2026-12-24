package com.jw.backend.roast;

import com.jw.backend.exception.RateLimitException;
import com.jw.backend.region.RiotRegion;
import com.jw.backend.service.RateLimitService;
import com.jw.backend.service.RiotApiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.jw.backend.roast.RoastTestData.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RoastServiceTest {

    @Mock private RiotApiService riot;
    @Mock private RoastAgent agent;
    @Mock private MatchRoastRepository repository;
    @Mock private RateLimitService limits;

    private RoastService service;
    private RoastDto fromAi;

    @BeforeEach
    void setUp() {
        service = new RoastService(riot, agent, repository, limits, MAPPER);
        RoastDto rules = new RuleVerdict(facts(), 100).toDto();
        fromAi = new RoastDto(MATCH_ID, 100, false, "ai", rules.worst(), rules.feeder(), rules.tried(), rules.outro(), rules.evidence(), rules.steps());
        when(riot.getMatchDetail(MATCH_ID, RiotRegion.NA)).thenReturn(detailJson(420, 1560));
        when(riot.tryGetMatchTimeline(MATCH_ID, RiotRegion.NA)).thenReturn(timelineJson());
        when(limits.tryReserveRoast(anyString())).thenReturn(true);
        when(agent.investigate(any(), anyInt())).thenReturn(new RoastAgent.Result(fromAi, 9000, 500));
        when(repository.findByMatchIdAndTeamId(anyString(), anyInt())).thenReturn(Optional.empty());
    }

    private RoastDto roast(String puuid) {
        return service.roast(MATCH_ID, RiotRegion.NA, puuid, "sam");
    }

    private MatchRoast stored(String source, Duration age) {
        MatchRoast row = new MatchRoast(MATCH_ID, 100);
        RoastDto roast = "ai".equals(source) ? fromAi : new RuleVerdict(facts(), 100).toDto();
        row.update(source, MAPPER.writeValueAsString(roast), 1, 1);
        ReflectionTestUtils.setField(row, "createdAt", Instant.now().minus(age));
        when(repository.findByMatchIdAndTeamId(MATCH_ID, 100)).thenReturn(Optional.of(row));
        return row;
    }

    @Test
    void newVerdict_isStored() {
        assertEquals(fromAi, roast("p3"));
        ArgumentCaptor<MatchRoast> saved = ArgumentCaptor.forClass(MatchRoast.class);
        verify(repository).save(saved.capture());
        assertEquals("ai", saved.getValue().getSource());
        assertEquals(fromAi, MAPPER.readValue(saved.getValue().getContent(), RoastDto.class));
    }

    @Test
    void storedVerdict_costsNothing() {
        stored("ai", Duration.ofDays(90));
        assertEquals(fromAi, roast("p3"));
        verifyNoInteractions(agent, limits);
    }

    @Test
    void judgesTheViewersTeam_orTheLosersWithoutAViewer() {
        roast("p8");
        verify(agent).investigate(any(), eq(200));
        roast(null);
        roast("somebody-else");
        verify(agent, times(2)).investigate(any(), eq(100));
    }

    @Test
    void overTheLimit_usesTheRulesAndDoesNotStoreThem() {
        when(limits.tryReserveRoast("sam")).thenReturn(false);
        assertEquals("rules", roast("p3").source());
        verifyNoInteractions(agent);
        verify(repository, never()).save(any());
    }

    @Test
    void failedAgent_storesTheRulesAndTriesAgainADayLater() {
        when(agent.investigate(any(), anyInt())).thenReturn(new RoastAgent.Result(null, 5000, 100));
        assertEquals("rules", roast("p3").source());
        verify(repository).save(any());

        stored("rules", Duration.ofHours(1));
        assertEquals("rules", roast("p3").source());
        verify(agent, times(1)).investigate(any(), anyInt());

        MatchRoast old = stored("rules", Duration.ofHours(25));
        when(agent.investigate(any(), anyInt())).thenReturn(new RoastAgent.Result(fromAi, 1, 1));
        assertEquals("ai", roast("p3").source());
        assertEquals("ai", old.getSource());
    }

    @Test
    void worksWithoutATimelineAndWhenAnotherServerStoredItFirst() {
        when(riot.tryGetMatchTimeline(any(), any())).thenReturn(null);
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
        assertEquals(fromAi, roast("p3"));
    }

    @Test
    void aram_isRefusedBeforeAnythingIsSpent() {
        when(riot.getMatchDetail(MATCH_ID, RiotRegion.NA)).thenReturn(detailJson(450, 1560));
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> roast("p3"));
        assertEquals(422, e.getStatusCode().value());
        verifyNoInteractions(agent, limits);
    }

    @Test
    void oneUserCannotKeepTheServerBusy() throws Exception {
        CountDownLatch started = new CountDownLatch(3);
        CountDownLatch finish = new CountDownLatch(1);
        when(riot.getMatchDetail(MATCH_ID, RiotRegion.NA)).thenAnswer(i -> {
            started.countDown();
            assertTrue(finish.await(10, TimeUnit.SECONDS));
            return detailJson(420, 1560);
        });
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            List<Future<RoastDto>> three = List.of(pool.submit(() -> roast("p3")), pool.submit(() -> roast("p3")), pool.submit(() -> roast("p3")));
            assertTrue(started.await(10, TimeUnit.SECONDS));
            assertThrows(RateLimitException.class, () -> roast("p3"));
            finish.countDown();
            for (Future<RoastDto> f : three) assertEquals(fromAi, f.get(10, TimeUnit.SECONDS));
        }
        assertEquals(fromAi, roast("p3")); // and afterwards it works again
    }

    @Test
    void twoPeopleAtOnce_payForOneVerdict() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        when(agent.investigate(any(), anyInt())).thenAnswer(i -> {
            started.countDown();
            assertTrue(finish.await(10, TimeUnit.SECONDS));
            return new RoastAgent.Result(fromAi, 1, 1);
        });
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<RoastDto> first = pool.submit(() -> roast("p3"));
            assertTrue(started.await(10, TimeUnit.SECONDS));
            Future<RoastDto> second = pool.submit(() -> roast("p1"));
            // The second one starts waiting right after reading the match
            verify(riot, timeout(5000).times(2)).getMatchDetail(MATCH_ID, RiotRegion.NA);
            Thread.sleep(200);
            finish.countDown();
            assertEquals(fromAi, first.get(10, TimeUnit.SECONDS));
            assertEquals(fromAi, second.get(10, TimeUnit.SECONDS));
        }
        verify(agent, times(1)).investigate(any(), anyInt());
    }
}
