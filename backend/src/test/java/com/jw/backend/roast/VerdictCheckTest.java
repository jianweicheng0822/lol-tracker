package com.jw.backend.roast;

import com.jw.backend.roast.RoastDto.Line;
import com.jw.backend.roast.VerdictCheck.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.jw.backend.roast.RoastTestData.facts;
import static org.junit.jupiter.api.Assertions.*;

class VerdictCheckTest {

    private final MatchFacts facts = facts();
    private final FactBook book = new FactBook();
    private String ahriLane;
    private String ahriSummary;
    private String alistar;
    private String graves;

    @BeforeEach
    void lookThingsUp() {
        RoastTools tools = new RoastTools(facts, 100, book);
        String overview = tools.overview();
        ahriSummary = idOf(overview, "Ahri (mid)");
        alistar = idOf(overview, "Alistar (support)");
        graves = idOf(overview, "Graves (jungle)");
        ahriLane = idOf(tools.run("compare_lane", "Ahri"), "Ahri finished");
    }

    private static String idOf(String text, String start) {
        String line = text.lines().filter(l -> l.contains("] " + start)).findFirst().orElseThrow();
        return line.substring(1, line.indexOf(']'));
    }

    private List<String> check(Accused worst, Accused feeder, Accused tried) {
        Verdict v = new Verdict(worst, feeder, tried, new Line("Ban {Katarina}.", "禁了{Katarina}。"));
        return VerdictCheck.problems(v, facts, 100, book, new RuleVerdict(facts, 100));
    }

    private List<String> checkWorstLine(String en, String zh) {
        return check(new Accused("Ahri", List.of(ahriLane), new Line(en, zh)), feeder(), tried());
    }

    private Accused worst() {
        return new Accused("Ahri", List.of(ahriLane), new Line("{Ahri}! 10.5k damage.", "{Ahri}！10484伤害。"));
    }

    private Accused feeder() {
        return new Accused("Alistar", List.of(alistar), new Line("{Alistar}, 11 deaths.", "{Alistar}死了11次。"));
    }

    private Accused tried() {
        return new Accused("Graves", List.of(graves), new Line("{Graves}! 7 kills.", "{Graves}！7杀。"));
    }

    private static void assertProblem(List<String> problems, String part) {
        assertTrue(problems.stream().anyMatch(p -> p.contains(part)), "Expected \"" + part + "\" in " + problems);
    }

    @Test
    void acceptsAVerdictBackedByFacts() {
        assertEquals(List.of(), check(worst(), feeder(), tried()));
    }

    @Test
    void rejectsUnbelievablePicks() {
        assertProblem(check(new Accused("Katarina", List.of(ahriLane), worst().line()), feeder(), tried()), "on the accused team");
        assertProblem(check(worst(), worst(), tried()), "different champions");
        Line shenLine = new Line("{Shen}!", "{Shen}！");
        assertProblem(check(new Accused("Graves", List.of(graves), tried().line()), feeder(),
                new Accused("Shen", List.of(ahriSummary), shenLine)), "not a believable worst player");
        assertProblem(check(worst(), new Accused("Shen", List.of(alistar), shenLine), tried()), "feeder has to be Alistar:");
    }

    @Test
    void rejectsMissingOrMadeUpEvidence() {
        Line line = worst().line();
        assertProblem(check(new Accused("Ahri", List.of(), line), feeder(), tried()), "Cite evidence");
        assertProblem(check(new Accused("Ahri", List.of("F999"), line), feeder(), tried()), "doesn't exist");
        assertProblem(check(new Accused("Ahri", List.of(alistar), line), feeder(), tried()), "isn't about Ahri");
        assertProblem(check(new Accused("Ahri", List.of(ahriSummary), line), feeder(), tried()), "from a tool call");
    }

    @Test
    void rejectsNumbersNobodyToldIt() {
        assertProblem(checkWorstLine("{Ahri}, 12 deaths.", "{Ahri}！"), "number 12");
        assertProblem(checkWorstLine("{Ahri} died at 7:45.", "{Ahri}！"), "number 7:45");
        assertProblem(checkWorstLine("{Ahri}!", "{Ahri}打了5万伤害。"), "number 5万");
        assertProblem(checkWorstLine("{Ahri} died nine times.", "{Ahri}！"), "as digits");
        assertProblem(checkWorstLine("{Ahri}!", "{Ahri}死了九次。"), "as digits");
    }

    @Test
    void aNumberMustMeanWhatTheLineSaysItMeans() {
        // 10 is in the facts (10484 damage, 10 minutes...), but Ahri had 2 kills, 9 deaths and 1 assist
        assertProblem(checkWorstLine("{Ahri}, 9 kills.", "{Ahri}！"), "says 9 kills, but Ahri had 2");
        assertProblem(checkWorstLine("{Ahri}!", "{Ahri}！9杀。"), "says 9 kills, but Ahri had 2");
        assertProblem(checkWorstLine("{Ahri}, 3 deaths.", "{Ahri}死了3次。"), "says 3 deaths, but Ahri had 9");
        assertProblem(checkWorstLine("{Ahri} went 9/2/1.", "{Ahri}！"), "score 9/2/1");
        // Katarina killed Ahri 2 times, so those 2 deaths are fine
        assertEquals(List.of(), checkWorstLine("{Ahri}, that was a 1v9.", "{Ahri}，这是1打9啊。"));
        assertEquals(List.of(), checkWorstLine("{Ahri} went 2/9/1, 2 deaths to {Katarina}.", "{Ahri}2杀9死。"));
    }

    @Test
    void rejectsUnknownNamesAndEmptyOrLongLines() {
        assertProblem(checkWorstLine("{Teemo} did it.", "{Ahri}！"), "isn't in this match");
        assertProblem(checkWorstLine("{Ahri}, why {", "{Ahri}！"), "stray curly brace");
        assertProblem(checkWorstLine("", "{Ahri}！"), "is empty");
        assertProblem(checkWorstLine("a".repeat(300), "{Ahri}！"), "too long");
    }

    @Test
    void numbersMayBeShortenedButNotChanged() {
        List<String> told = List.of("Ahri had 20544 damage, 1/9/2, 44% at 12:05");
        assertEquals(List.of(), VerdictCheck.unsupportedNumbers("20.5k, 21k, 2万, 20,544, 9 deaths, 44%, 1 job, 12:05", told));
        assertEquals(Set.of("25k", "10", "12:06"), Set.copyOf(VerdictCheck.unsupportedNumbers("25k and 10 at 12:06", told)));
    }
}
