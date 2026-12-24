package com.jw.backend.roast;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.jw.backend.roast.RoastTestData.*;
import static org.junit.jupiter.api.Assertions.*;

/** The agent loop with a scripted model in place of OpenAI. */
class RoastAgentTest {

    /** Answers with the next reply in the script (the last one repeats) and keeps what it was sent. */
    private static class ScriptedModel extends ResponsesClient {
        final List<JsonNode> requests = new ArrayList<>();
        final List<String> replies;

        ScriptedModel(String... replies) {
            super("no-key", MAPPER);
            this.replies = List.of(replies);
        }

        @Override
        public JsonNode create(Map<String, Object> request) {
            requests.add(json(MAPPER.writeValueAsString(request)));
            String reply = replies.get(Math.min(requests.size(), replies.size()) - 1);
            if (reply.equals("down")) throw new IllegalStateException("connection refused");
            return json(reply);
        }
    }

    private static String reply(Object... output) {
        return MAPPER.writeValueAsString(Map.of("status", "completed", "output", List.of(output),
                "usage", Map.of("input_tokens", 100, "output_tokens", 10)));
    }

    private static Map<String, Object> lookup(String tool, String champion) {
        return Map.of("type", "function_call", "call_id", "c-" + tool + champion, "name", tool,
                "arguments", champion == null ? "{}" : "{\"champion\":\"" + champion + "\"}");
    }

    private static Map<String, Object> message(Object content) {
        return Map.of("type", "message", "content", List.of(Map.of("type", "output_text", "text", MAPPER.writeValueAsString(content))));
    }

    /** F12 is the first fact looked up: it comes after the match line and ten player lines. */
    private static Map<String, Object> picks(String worstEvidence) {
        return message(Map.of("worst", accused("Ahri", worstEvidence), "feeder", accused("Alistar", "F6"), "tried", accused("Graves", "[F3]")));
    }

    private static Map<String, Object> accused(String champion, String evidence) {
        return Map.of("champion", champion, "evidence", List.of(evidence));
    }

    private static Map<String, Object> lines(String worstLine) {
        return message(Map.of("worst", line(worstLine), "feeder", line("{Alistar}, 11 deaths."), "tried", line("{Graves}! 7 kills."),
                "outro", Map.of("en", "0 to 8 in towers. Thanks Katarina. And {Zac. And {Ahri}.", "zh", "塔0比8。谢谢Katarina。"),
                "worst_charge", line("9 deaths"), "feeder_charge", line("11 deaths"), "tried_charge", line("7 kills, no help"),
                "evidence", Map.of("label", line("Towers"), "value", "0 : 8")));
    }

    private static Map<String, Object> line(String text) {
        return Map.of("en", text, "zh", text);
    }

    private static RoastAgent.Result run(ScriptedModel model) {
        return new RoastAgent(model, MAPPER, new RoastWriter(model, MAPPER, "writer-model"), itemNames(), "test-model").investigate(facts(), 100);
    }

    @Test
    void looksThingsUpThenGivesAVerdict() {
        ScriptedModel model = new ScriptedModel(
                reply(lookup("compare_lane", "Ahri"), lookup("get_objectives", null)), reply(picks("F12")), reply(lines("{Ahri}! 9 deaths.")));
        RoastAgent.Result result = run(model);

        assertEquals("ai", result.roast().source());
        assertEquals("Ahri", result.roast().worst().champion());
        assertEquals(List.of("compare_lane:Ahri", "get_objectives"), result.roast().steps());
        assertEquals(300, result.inputTokens());
        assertEquals(30, result.outputTokens());
        assertEquals(List.of("test-model", "test-model", "writer-model"), model.requests.stream().map(r -> r.path("model").asText("")).toList());
        // Plain champion names become placeholders, so the page can translate them
        assertEquals("0:8", result.roast().evidence().value());
        assertEquals("9 deaths", result.roast().worst().charge().en());
        assertEquals("0 to 8 in towers. Thanks {Katarina}. And {Zac}. And {Ahri}.", result.roast().outro().en());

        assertEquals("required", model.requests.get(0).path("tool_choice").asText(""));
        String second = model.requests.get(1).path("input").toString();
        assertTrue(second.contains("Katarina killed Ahri 2 times (1 of them solo)"), second);
        assertTrue(second.contains("The enemy took dragon at 16:30"), second);
    }

    @Test
    void neverSendsPlayerNamesOrIds() {
        ScriptedModel model = new ScriptedModel(
                reply(lookup("compare_lane", "Ahri"), lookup("get_deaths", "Ahri"), lookup("get_early_impact", "Graves")),
                reply(picks("F12")), reply(lines("{Ahri}! 9 deaths.")));
        assertNotNull(run(model).roast());
        assertEquals(3, model.requests.size());
        for (JsonNode request : model.requests) {
            assertFalse(request.toString().contains("SecretName"));
            assertFalse(request.toString().contains("p3"));
        }
    }

    @Test
    void getsOneChanceToFixAMadeUpNumber() {
        ScriptedModel model = new ScriptedModel(reply(lookup("compare_lane", "Ahri")),
                reply(picks("F12")), reply(lines("{Ahri}! 42 deaths.")), reply(lines("{Ahri}! 9 deaths.")));
        assertEquals("{Ahri}! 9 deaths.", run(model).roast().worst().line().en());
        assertTrue(model.requests.get(3).path("input").toString().contains("The number 42"));
    }

    @Test
    void getsOneChanceToFixItsEvidence() {
        ScriptedModel model = new ScriptedModel(reply(lookup("compare_lane", "Ahri")),
                reply(picks("F999")), reply(picks("F12")), reply(lines("{Ahri}! 9 deaths.")));
        assertNotNull(run(model).roast());
        assertTrue(model.requests.get(2).path("input").toString().contains("doesn't exist"));
    }

    @Test
    void givesUpAfterASecondBadVerdict() {
        ScriptedModel model = new ScriptedModel(reply(lookup("compare_lane", "Ahri")), reply(picks("F12")), reply(lines("{Ahri}! 42 deaths.")));
        RoastAgent.Result result = run(model);
        assertNull(result.roast());
        assertEquals(4, model.requests.size());
        assertEquals(400, result.inputTokens()); // still counted
    }

    @Test
    void anEndlessInvestigationIsCutOff() {
        ScriptedModel model = new ScriptedModel(reply(lookup("compare_lane", "Ahri"), lookup("get_deaths", "Ahri"),
                lookup("compare_lane", "Shen"), lookup("get_deaths", "Shen")));
        assertNull(run(model).roast());
        assertEquals(RoastAgent.MAX_TURNS, model.requests.size());
        assertEquals("none", model.requests.get(3).path("tool_choice").asText(""));
        assertTrue(model.requests.get(4).path("input").toString().contains("No more lookups"));
    }

    @Test
    void survivesAnOutageAnUnfinishedReplyAndGarbage() {
        assertNull(run(new ScriptedModel(reply(lookup("compare_lane", "Ahri")), reply(picks("F12")), "down")).roast());
        assertNull(run(new ScriptedModel("down")).roast());
        assertNull(run(new ScriptedModel("{\"status\":\"incomplete\"}")).roast());
        assertNull(run(new ScriptedModel(reply(Map.of("type", "message", "content", List.of(Map.of("text", "I refuse")))))).roast());
    }

    @Test
    void extrasTellWhatAPlayerEndedWith() {
        String ahri = new RoastTools(facts(), 100, new FactBook(), ITEMS).run("get_extras", "Ahri");
        assertTrue(ahri.contains("Ahri ended the game with 1 finished big items: Zhonya's Hourglass (中娅沙漏); lane opponent Katarina had 2"), ahri);
        assertTrue(ahri.contains("still had the starting item Doran's Ring (多兰之戒) when the game ended after 26 minutes"), ahri);
        assertTrue(ahri.contains("3 empty item slots"), ahri);
        assertTrue(ahri.contains("bought 0 control wards (真眼); lane opponent Katarina bought 2"), ahri);
        // Without item names the rest still works
        String noItems = new RoastTools(facts(), 100, new FactBook(), Map.of()).run("get_extras", "Ahri");
        assertTrue(noItems.contains("control wards") && !noItems.contains("item"), noItems);
    }

    @Test
    void readsItemsFromDataDragon() {
        JsonNode en = json("{\"data\":{\"1\":{\"name\":\"Rabadon's Deathcap\",\"gold\":{\"total\":3500}},\"2\":{\"name\":\"Rod\",\"gold\":{\"total\":2100},\"into\":[\"1\"]}}}");
        JsonNode zh = json("{\"data\":{\"1\":{\"name\":\"灭世者的死亡之帽\"}}}");
        assertEquals(Map.of(1, new ItemNames.Item("Rabadon's Deathcap", "灭世者的死亡之帽", true), 2, new ItemNames.Item("Rod", "Rod", false)),
                ItemNames.parse(en, zh));
    }

    @Test
    void toolsExplainBadArguments() {
        RoastTools tools = new RoastTools(facts(), 100, new FactBook(), ITEMS);
        assertTrue(tools.run("get_deaths", "Katarina").startsWith("No such champion on the accused team"));
        assertEquals("Unknown tool.", tools.run("delete_everything", "Ahri"));
        RoastTools noTimeline = new RoastTools(new MatchFacts(MATCH_ID, json(detailJson(420, 1560)), null), 100, new FactBook(), Map.of());
        assertTrue(noTimeline.run("get_deaths", "Ahri").contains("aren't available"));
        assertTrue(noTimeline.run("get_objectives", null).contains("aren't available"));
    }
}
