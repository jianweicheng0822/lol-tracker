package com.jw.backend.roast;

import com.jw.backend.roast.MatchFacts.*;
import org.junit.jupiter.api.Test;

import java.util.List;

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
    void namesThePlaceFromTheTeamsSide() {
        assertEquals("in bot lane", MatchFacts.place(12267, 1837, 100));
        assertEquals("in top lane", MatchFacts.place(1900, 12500, 100));
        assertEquals("in mid lane", MatchFacts.place(6709, 6552, 100));
        assertEquals("in the river", MatchFacts.place(5609, 8552, 100));
        assertEquals("in their own base", MatchFacts.place(3000, 3000, 100));
        assertEquals("in the enemy base", MatchFacts.place(3000, 3000, 200));
        assertEquals("in their own jungle", MatchFacts.place(3600, 7000, 100));
        assertEquals("in the enemy jungle", MatchFacts.place(3600, 7000, 200));
    }

    @Test
    void closingFactsTellTheStoryOfTheWholeGame() {
        assertEquals(List.of("Final score in kills: 16 for us, 39 for them, after 26 minutes", "We took 0 towers, they took 8",
                "We took 2 dragons, they took 2", "Our 5 players spent 22 minutes dead, added together",
                "Control wards (真眼) bought: 8 by us, 10 by them", "Their Zac stole 1 dragons, Barons or Heralds from us",
                "Their Katarina got 1 quadra kill (四杀) on us", "We never led in kills, not once"), RoastTools.closingFacts(facts, 100));
        // The winners were ahead in gold all game, so there's no comeback to mention
        assertEquals(5, RoastTools.closingFacts(facts, 200).size());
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
