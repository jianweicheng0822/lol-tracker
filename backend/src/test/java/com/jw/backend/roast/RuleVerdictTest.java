package com.jw.backend.roast;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

import static com.jw.backend.roast.RoastTestData.facts;
import static org.junit.jupiter.api.Assertions.*;

class RuleVerdictTest {

    @Test
    void blamesTheLanerWhoWasFarBehind_notTheSupportWithTheMostDeaths() {
        RoastDto roast = new RuleVerdict(facts(), 100).toDto();
        assertEquals("Ahri", roast.worst().champion());
        assertEquals("0:8", roast.evidence().value()); // the towers, like the outro
        assertEquals("Alistar", roast.feeder().champion());
        assertEquals("Graves", roast.tried().champion());
        assertEquals("rules", roast.source());
        assertFalse(roast.win());
        assertEquals("Katarina", roast.worst().compare().opponent());
        assertTrue(roast.worst().deathLog().isEmpty()); // only the feeder's deaths are shown
    }

    @Test
    void listsTheFeedersDeaths_withWhoDidItAndWhere() {
        assertEquals(List.of(
                new RoastDto.Death(440, "Vayne", List.of("Leona"), 12209, 4623),
                new RoastDto.Death(480, null, List.of(), 13000, 10000)), // a tower
                new RuleVerdict(facts(), 100).toDto().feeder().deathLog());

        MatchFacts noTimeline = new MatchFacts("NA1_1", RoastTestData.json(RoastTestData.detailJson(420, 1560)), null);
        assertTrue(new RuleVerdict(noTimeline, 100).toDto().feeder().deathLog().isEmpty());
    }

    @Test
    void readsVerdictsStoredBeforeDeathsWereIncluded() {
        JsonNode old = RoastTestData.MAPPER.valueToTree(new RuleVerdict(facts(), 100).toDto());
        ((ObjectNode) old.get("feeder")).put("killer", "Vayne").remove("deathLog");
        ((ObjectNode) old).remove("evidence");
        RoastDto roast = RoastTestData.MAPPER.readValue(old.toString(), RoastDto.class);
        assertEquals("Alistar", roast.feeder().champion());
        assertTrue(roast.feeder().deathLog().isEmpty());
        assertNull(roast.evidence());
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
