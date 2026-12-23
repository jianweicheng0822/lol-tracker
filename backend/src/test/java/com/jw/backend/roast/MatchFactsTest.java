package com.jw.backend.roast;

import com.jw.backend.roast.MatchFacts.*;
import org.junit.jupiter.api.Test;

import static com.jw.backend.roast.RoastTestData.*;
import static org.junit.jupiter.api.Assertions.*;

class MatchFactsTest {

    private final MatchFacts facts = facts();

    @Test
    void readsPlayersAndLanes() {
        Player ahri = facts.byPuuid("p3").orElseThrow();
        assertEquals("Ahri", ahri.champion());
        assertEquals(160, ahri.cs());
        assertEquals("Katarina", facts.laneOpponent(ahri).orElseThrow().champion());
        assertEquals(16, facts.teamKills(100));
        assertEquals(19, facts.killParticipation(ahri)); // 3 of 16
    }

    @Test
    void readsKillsAndWhatWasLostRightAfter() {
        Player ahri = facts.byPuuid("p3").orElseThrow();
        assertEquals(2, facts.deathsOf(ahri).size());
        assertTrue(facts.lostAfter(facts.deathsOf(ahri).get(0), 100).isEmpty());
        Objective lost = facts.lostAfter(facts.deathsOf(ahri).get(1), 100).orElseThrow();
        assertEquals("dragon", lost.name());
        assertEquals(990, lost.second());
        assertEquals("Katarina", facts.topKiller(ahri).orElseThrow().champion());
    }

    @Test
    void readsGoldAtTenAndFifteenMinutes() {
        Player katarina = facts.byPuuid("p8").orElseThrow();
        assertEquals(new Snapshot(5000, 60), facts.snapshot(10, katarina).orElseThrow());
        assertEquals(7500, facts.snapshot(15, katarina).orElseThrow().gold());
    }

    @Test
    void withoutTimeline_doesNotGuessWhoTheKillerWas() {
        MatchFacts noTimeline = new MatchFacts(MATCH_ID, json(detailJson(420, 1560)), null);
        assertFalse(noTimeline.hasTimeline());
        assertTrue(noTimeline.topKiller(noTimeline.byPuuid("p3").orElseThrow()).isEmpty());
    }

    @Test
    void refusesAramRemakesAndMissingPlayers() {
        assertNull(facts.unsupportedReason());
        assertNotNull(new MatchFacts(MATCH_ID, json(detailJson(450, 1560)), null).unsupportedReason());
        assertNotNull(new MatchFacts(MATCH_ID, json(detailJson(420, 200)), null).unsupportedReason());
        assertNotNull(new MatchFacts(MATCH_ID, json("{\"info\":{\"queueId\":420,\"gameDuration\":1500}}"), null).unsupportedReason());
    }
}
