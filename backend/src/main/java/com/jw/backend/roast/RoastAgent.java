package com.jw.backend.roast;

import com.jw.backend.roast.VerdictCheck.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The AI that investigates a match. It gets a summary, decides for itself what to look up with
 * {@link RoastTools}, then returns a verdict with evidence. {@link VerdictCheck} checks the verdict;
 * the agent gets one chance to fix it, then {@link RoastWriter} writes the lines. If either gives
 * up, the caller uses the rules.
 *
 * <p>Bounded on purpose: at most {@link #MAX_TOOL_CALLS} lookups, {@link #MAX_TURNS} model calls
 * and {@link #DEADLINE_MS}, so one match can't run up the bill or keep the page waiting.</p>
 */
@Service
public class RoastAgent {

    private static final Logger log = LoggerFactory.getLogger(RoastAgent.class);

    static final int MAX_TURNS = 7;
    static final int MAX_TOOL_CALLS = 12;
    /** No new model call starts after this. */
    static final long DEADLINE_MS = 30_000;
    /** No writer call starts after this, so an answer comes before Cloudflare gives up at 100 seconds. */
    private static final long WRITER_DEADLINE_MS = 50_000;
    private static final int MAX_OUTPUT_TOKENS = 3_000;

    static final String INSTRUCTIONS = """
            You investigate for a comedy show about League of Legends. You are given one team from a finished game. \
            Find out who dragged the team down. Someone else writes the jokes.

            HOW TO INVESTIGATE
            - Compare each player in the summary with the enemy in the same role first. The 2 or 3 with the biggest \
            gaps are your suspects, whether or not they died a lot. Look into each suspect with the tools before deciding.
            - Dying the most doesn't make someone the worst: a player with many deaths who took part in most kills may \
            have done more than a quiet laner who was far behind and never mattered.
            - When 2 suspects are close, blame the one with the biggest damage gap to their lane opponent, unless they \
            are a tank or support.
            - Judge supports and tanks by their job, not by damage or CS.
            - If the team won, "worst" is the player who got carried.

            THE VERDICT
            - worst: the one who dragged the team down. feeder: the player with the most deaths apart from worst; \
            if that is also the player with the most kills on the team and someone else died only 1 time less, pick \
            that other player. \
            tried: the one who did their job best. 3 different champions.
            - evidence: ids of the facts you rely on, such as F12, about that champion. For worst, include at \
            least 1 fact you looked up with a tool.
            """;

    private final ResponsesClient client;
    private final ObjectMapper objectMapper;
    private final String model;
    private final RoastWriter writer;
    private final ItemNames itemNames;

    public RoastAgent(ResponsesClient client, ObjectMapper objectMapper, RoastWriter writer, ItemNames itemNames,
                      @Value("${openai.model:gpt-6-luna}") String model) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.model = model;
        this.writer = writer;
        this.itemNames = itemNames;
    }

    /** @param roast null when the agent failed; the tokens were spent either way */
    public record Result(RoastDto roast, int inputTokens, int outputTokens) {}

    public Result investigate(MatchFacts facts, int teamId) {
        FactBook book = new FactBook();
        RoastTools tools = new RoastTools(facts, teamId, book, itemNames.forVersion(facts.gameVersion()));
        RuleVerdict rules = new RuleVerdict(facts, teamId);
        long start = System.currentTimeMillis();
        long deadline = start + DEADLINE_MS;
        List<Object> input = new ArrayList<>();
        input.add(Map.of("role", "user", "content", tools.overview()));
        List<String> steps = new ArrayList<>();
        int inputTokens = 0;
        int outputTokens = 0;
        boolean retried = false;

        try {
            for (int turn = 0; turn < MAX_TURNS && System.currentTimeMillis() < deadline; turn++) {
                boolean mustAnswer = steps.size() >= MAX_TOOL_CALLS || turn >= MAX_TURNS - 2;
                String toolChoice = turn == 0 ? "required" : mustAnswer ? "none" : "auto";
                JsonNode response = client.create(request(input, tools, facts, teamId, toolChoice));
                inputTokens += response.path("usage").path("input_tokens").asInt(0);
                outputTokens += response.path("usage").path("output_tokens").asInt(0);
                if (!"completed".equals(response.path("status").asText(""))) {
                    log.warn("Roast agent stopped for {}: response {}", facts.matchId(), response.path("status").asText(""));
                    break;
                }

                boolean calledTool = false;
                for (JsonNode item : response.path("output")) {
                    input.add(item); // the model needs its own reasoning and calls back on the next turn
                    String type = item.path("type").asText("");
                    if ("function_call".equals(type)) {
                        calledTool = true;
                        input.add(Map.of("type", "function_call_output", "call_id", item.path("call_id").asText(""),
                                "output", runTool(item, tools, steps)));
                    }
                }
                if (calledTool) continue;

                List<String> problems;
                Picks picks = null;
                try {
                    picks = parse(objectMapper.readTree(text(response)));
                    problems = VerdictCheck.pickProblems(picks, facts, teamId, book, rules);
                } catch (RuntimeException e) {
                    problems = List.of("The answer wasn't valid JSON of the required shape.");
                }
                if (problems.isEmpty()) {
                    RoastWriter.Result written = writer.write(facts, teamId, picks, book, tools, start + WRITER_DEADLINE_MS);
                    log.info("Roast tokens for {}: investigation {} + {}, writer {} + {}", facts.matchId(),
                            inputTokens, outputTokens, written.inputTokens(), written.outputTokens());
                    return new Result(written.lines() == null ? null : toDto(picks, written.lines(), facts, teamId, steps),
                            inputTokens + written.inputTokens(), outputTokens + written.outputTokens());
                }
                log.info("Roast verdict for {} rejected: {}", facts.matchId(), problems);
                if (retried) break;
                retried = true;
                input.add(Map.of("role", "user", "content",
                        "Your verdict was rejected. Fix these problems and answer again:\n- " + String.join("\n- ", problems)));
            }
        } catch (RuntimeException e) {
            log.warn("Roast agent failed for {}: {}", facts.matchId(), e.getMessage());
        }
        return new Result(null, inputTokens, outputTokens);
    }

    /** The text of a response, without its reasoning and tool calls. */
    static String text(JsonNode response) {
        StringBuilder text = new StringBuilder();
        for (JsonNode item : response.path("output")) {
            if (!"message".equals(item.path("type").asText(""))) continue;
            for (JsonNode part : item.path("content")) text.append(part.path("text").asText(""));
        }
        return text.toString();
    }

    private String runTool(JsonNode call, RoastTools tools, List<String> steps) {
        if (steps.size() >= MAX_TOOL_CALLS) return "No more lookups. Give your verdict now.";
        String name = call.path("name").asText("");
        String champion;
        try {
            champion = objectMapper.readTree(call.path("arguments").asText("{}")).path("champion").asText("");
        } catch (RuntimeException e) {
            champion = ""; // the tool answers with the names it accepts
        }
        steps.add(champion.isEmpty() ? name : name + ":" + champion);
        return tools.run(name, champion);
    }

    private Map<String, Object> request(List<Object> input, RoastTools tools, MatchFacts facts, int teamId, String toolChoice) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("model", model);
        request.put("instructions", INSTRUCTIONS);
        request.put("input", input);
        request.put("tools", tools.definitions());
        request.put("tool_choice", toolChoice);
        request.put("reasoning", Map.of("effort", "low"));
        request.put("max_output_tokens", MAX_OUTPUT_TOKENS);
        // Nothing is kept at OpenAI between turns, so the reasoning travels with us, encrypted
        request.put("store", false);
        request.put("include", List.of("reasoning.encrypted_content"));
        request.put("text", Map.of("format", Map.of("type", "json_schema", "name", "verdict", "strict", true,
                "schema", schema(facts.team(teamId).stream().map(MatchFacts.Player::champion).toList()))));
        return request;
    }

    private static Map<String, Object> schema(List<String> champions) {
        Map<String, Object> text = Map.of("type", "string");
        Map<String, Object> accused = object(List.of("champion", "evidence"),
                Map.of("type", "string", "enum", champions), Map.of("type", "array", "items", text));
        return object(List.of("worst", "feeder", "tried"), accused, accused, accused);
    }

    @SafeVarargs
    static Map<String, Object> object(List<String> names, Map<String, Object>... types) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (int i = 0; i < names.size(); i++) properties.put(names.get(i), types[i]);
        return Map.of("type", "object", "properties", properties, "required", names, "additionalProperties", false);
    }

    private static Picks parse(JsonNode v) {
        return new Picks(accused(v.path("worst")), accused(v.path("feeder")), accused(v.path("tried")));
    }

    private static Accused accused(JsonNode a) {
        List<String> evidence = new ArrayList<>();
        for (JsonNode id : a.path("evidence")) evidence.add(id.asText("").replaceAll("[\\[\\]\\s]", ""));
        return new Accused(a.path("champion").asText(""), evidence);
    }

    private static RoastDto toDto(Picks v, Lines lines, MatchFacts facts, int teamId, List<String> steps) {
        MatchFacts.Player worst = facts.onTeam(teamId, v.worst().champion()).orElseThrow();
        MatchFacts.Player feeder = facts.onTeam(teamId, v.feeder().champion()).orElseThrow();
        MatchFacts.Player tried = facts.onTeam(teamId, v.tried().champion()).orElseThrow();
        return new RoastDto(facts.matchId(), teamId, worst.win(), "ai",
                RuleVerdict.pick(facts, worst, lines.worst(), lines.worstCharge(), true, false),
                feeder.deaths() < RuleVerdict.MIN_FEEDER_DEATHS ? null
                        : RuleVerdict.pick(facts, feeder, lines.feeder(), lines.feederCharge(), false, true),
                RuleVerdict.pick(facts, tried, lines.tried(), lines.triedCharge(), false, false),
                lines.outro(), lines.evidence(), List.copyOf(steps));
    }
}
