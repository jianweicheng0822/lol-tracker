package com.jw.backend.roast;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.jw.backend.roast.RoastTestData.facts;
import static org.junit.jupiter.api.Assertions.*;

class RuleVerdictTest {

    @Test
    void blamesTheLanerWhoWasFarBehind_notTheSupportWithTheMostDeaths() {
        RoastDto roast = new RuleVerdict(facts(), 100).toDto();
        assertEquals("Ahri", roast.worst().champion());
        assertEquals("Alistar", roast.feeder().champion());
        assertEquals("Graves", roast.tried().champion());
        assertEquals("rules", roast.source());
        assertFalse(roast.win());
        assertEquals("Katarina", roast.worst().compare().opponent());
        assertNull(roast.feeder().killer()); // no timeline kill of Alistar, so nobody is named
    }

    @Test
    void theTopKillerIsNotTheFeederWhenSomeoneElseDiedAboutAsMuch() {
        // With Katarina at 4 kills, Vayne (11 kills, 5 deaths) is the team's top killer; Leona also died 5 times
        String detail = RoastTestData.detailJson(420, 1560).replace("\"kills\":14", "\"kills\":4");
        MatchFacts facts = new MatchFacts("NA1_2", RoastTestData.json(detail), null);
        assertEquals(List.of("Leona"), champions(RuleVerdict.feeders(facts, facts.byPuuid("p6").orElseThrow())));
        // Nobody else comes close to Alistar's 11 deaths
        assertEquals(List.of("Alistar"), champions(RuleVerdict.feeders(facts, facts.byPuuid("p3").orElseThrow())));
    }

    private static List<String> champions(List<MatchFacts.Player> players) {
        return players.stream().map(MatchFacts.Player::champion).toList();
    }

    @Test
    void winningTeam_hasSomeoneWhoGotCarried() {
        RoastDto roast = new RuleVerdict(facts(), 200).toDto();
        assertTrue(roast.win());
        assertEquals(200, roast.teamId());
        assertNotEquals("Katarina", roast.worst().champion());
        assertTrue(roast.worst().line().en().contains("you still won"));
    }

    @Test
    void sameMatchAlwaysGetsTheSameLinesInBothLanguages() {
        RoastDto first = new RuleVerdict(facts(), 100).toDto();
        assertEquals(first, new RuleVerdict(facts(), 100).toDto());
        for (RoastDto.Line line : List.of(first.worst().line(), first.feeder().line(), first.tried().line(), first.outro())) {
            assertFalse(line.en().isBlank());
            assertFalse(line.zh().isBlank());
        }
        assertTrue(first.worst().line().en().contains("{Ahri}"));
    }
}
