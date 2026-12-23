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
 * {@link RoastTools}, then returns a verdict with evidence and jokes. {@link VerdictCheck} checks
 * the verdict; the agent gets one chance to fix it, and after that the caller uses the rules.
 *
 * <p>Bounded on purpose: at most {@link #MAX_TOOL_CALLS} lookups, {@link #MAX_TURNS} model calls
 * and {@link #DEADLINE_MS}, so one match can't run up the bill or keep the page waiting.</p>
 */
@Service
public class RoastAgent {

    private static final Logger log = LoggerFactory.getLogger(RoastAgent.class);

    static final int MAX_TURNS = 7;
    static final int MAX_TOOL_CALLS = 8;
    /** No new model call starts after this. */
    static final long DEADLINE_MS = 30_000;
    private static final int MAX_OUTPUT_TOKENS = 3_000;

    /**
     * Examples of a "worst" line. Each match is shown one of them: the model leans on whatever
     * example it sees, so a fixed one would give every match the same joke.
     */
    static final List<String> WORST_EXAMPLES = List.of(
            "\"{Lux}, 4k damage. {Zed} did 30k. Were you two even in the same game?\" / \"{Lux}，4k伤害。{Zed}打了30k，你俩玩的是同一局吗？\"",
            "\"{Lux}, 4k damage. {Zed} did 30k. Did he borrow your share?\" / \"{Lux}，4k伤害。{Zed}打了30k，你那份是不是也借给他打了？\"",
            "\"{Nasus}, 9 deaths. {Darius} is asking when you're free to play again.\" / \"{Nasus}死了9次。{Darius}想加你好友，问你明天几点上线。\"",
            "\"{Yasuo}, 1 kill, 9 deaths. You had fun. The rest of us had a meeting about it.\" / \"{Yasuo}，1杀9死。你倒是玩爽了，我们在给你写检讨。\"",
            "\"{Lux}, 4k damage. I thought you disconnected and nearly reported it.\" / \"{Lux}，4k伤害。我还以为你掉线了，差点帮你点重连。\"",
            "\"{Nasus}, 4000 gold behind. Were you paying {Darius} an allowance?\" / \"{Nasus}落后4000金币。你这是给{Darius}发零花钱呢？\"");

    static final String INSTRUCTIONS = """
            You are the announcer of a comedy show about League of Legends. You are given one team from a finished \
            game. Investigate who dragged the team down, then roast them out loud.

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

            THE LINES
            - You are the friend in the voice chat who teases everyone after the game. Talk straight to the player as \
            "you" (你), the way friends rib each other: cheeky, warm, never a report. Short sentences. Rhetorical \
            questions are great.
            - They are read aloud over a drum roll and big pictures. Under 25 words in en, under 40 characters in zh: \
            name, 1 damning number (2 at most), then the joke. The joke matters more than the numbers; a line that only \
            lists stats or towers lost is a failure.
            - The joke must be about what this player did in this game, and someone who hears only this line must get it \
            at once. Good targets: the gap to their lane opponent, how happy the enemy was to see them, how little \
            anyone noticed them. No riddles and no abstract metaphors.
            - Fill ideas first: for worst, feeder and tried, 3 different jokes each, in Chinese. Then use the one friends \
            would laugh at most. Use a different kind of joke for each player.
            - tried must be as funny as worst. The joke is how unfair it was: they did the work, the team wasted it (or, \
            after a win, got a free ride). Tease the teammates through them. Plain praise like "you were everywhere" \
            or "you kept showing up" (你尽力了, 你都到了) is a failure. In en: "{Vi}, in on 75% of the kills. That's not \
            jungling, that's charity work." "{Thresh}, 25 assists. Your team doesn't owe you honor, they owe you a \
            salary." In zh: "{Vi}，75%的人头都有你。你这不叫打野，叫扶贫。" "{Thresh}25个助攻。队友欠你的不是点赞，是工资。"
            - outro is about next game: who to ban, or what to do \
            differently, because of what happened in this one. It names a champion. Vary it: \
            a ban, a role swap, a pick to avoid, a favor to ask. Not "a quieter lane" (清静一局).
            - The style to aim for, in en: "{Nasus}, you died 10 times. {Darius} was happier to see you than his own minions." "{Jinx}, 12 kills and \
            still a loss. Bro, stop carrying these people." outro: "Next game, {Lux} plays support. {Zed} already sent a thank-you note."
            - zh is not a translation of en, it is how Chinese players tease each other on voice. The style to aim for: \
            "{Nasus}死了10次。{Darius}看见你，比看见小兵还亲。" \
            "{Jinx}12杀还输了。兄弟，下把别带他们了。" outro: "下把{Lux}去打辅助吧，{Zed}都不好意思再杀了。" Never use stiff written \
            words such as 目标, 阵亡, 参与率 or 参团率. Say 上路, 中路, 下路, 打野 and 辅助 for the roles.
            - Those examples show the tone. Write your own jokes, don't reuse them. Avoid worn-out comparisons: punch \
            cards, loyalty cards, frequent flyers, deliveries, buffets, revolving doors, cooking, bank statements.
            - Roast the play, never the person: no insults about intelligence, identity, health or real life, no \
            swearing, no telling anyone to quit or uninstall.
            - Never invent anything the facts don't say: no missed skill shots, no wards, no chat messages. \
            Say "solo kill" (单杀) only when the fact says solo. Vision score is a score, not a number of wards.
            - Every number must come from a fact about that champion, copied exactly or shortened like 20.5k. \
            Write numbers as digits. Do not calculate new numbers.
            - Always write every champion's name as a placeholder in curly braces, spelled exactly as given: {MonkeyKing}.
            """;

    private final ResponsesClient client;
    private final ObjectMapper objectMapper;
    private final String model;

    public RoastAgent(ResponsesClient client, ObjectMapper objectMapper,
                      @Value("${openai.model:gpt-6-luna}") String model) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.model = model;
    }

    /** @param roast null when the agent failed; the tokens were spent either way */
    public record Result(RoastDto roast, int inputTokens, int outputTokens) {}

    public Result investigate(MatchFacts facts, int teamId) {
        FactBook book = new FactBook();
        RoastTools tools = new RoastTools(facts, teamId, book);
        RuleVerdict rules = new RuleVerdict(facts, teamId);
        long deadline = System.currentTimeMillis() + DEADLINE_MS;
        List<Object> input = new ArrayList<>();
        String example = WORST_EXAMPLES.get(Math.floorMod(facts.matchId().hashCode(), WORST_EXAMPLES.size()));
        input.add(Map.of("role", "user", "content", tools.overview() + "\nThe tone for the worst line (don't copy it): " + example));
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

                StringBuilder text = new StringBuilder();
                boolean calledTool = false;
                for (JsonNode item : response.path("output")) {
                    input.add(item); // the model needs its own reasoning and calls back on the next turn
                    String type = item.path("type").asText("");
                    if ("function_call".equals(type)) {
                        calledTool = true;
                        input.add(Map.of("type", "function_call_output", "call_id", item.path("call_id").asText(""),
                                "output", runTool(item, tools, steps)));
                    } else if ("message".equals(type)) {
                        for (JsonNode part : item.path("content")) text.append(part.path("text").asText(""));
                    }
                }
                if (calledTool) continue;

                List<String> problems;
                Verdict verdict = null;
                try {
                    verdict = withPlaceholders(parse(objectMapper.readTree(text.toString())), facts);
                    problems = VerdictCheck.problems(verdict, facts, teamId, book, rules);
                } catch (RuntimeException e) {
                    problems = List.of("The answer wasn't valid JSON of the required shape.");
                }
                if (problems.isEmpty()) {
                    return new Result(toDto(verdict, facts, teamId, steps), inputTokens, outputTokens);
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
        Map<String, Object> line = object(List.of("en", "zh"), text, text);
        Map<String, Object> accused = object(List.of("champion", "evidence", "line"),
                Map.of("type", "string", "enum", champions), Map.of("type", "array", "items", text), line);
        // Ideas come first so the model drafts before it commits; only the final lines are used
        Map<String, Object> ideas = Map.of("type", "array", "items", text);
        return object(List.of("ideas", "worst", "feeder", "tried", "outro"), ideas, accused, accused, accused, line);
    }

    @SafeVarargs
    private static Map<String, Object> object(List<String> names, Map<String, Object>... types) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (int i = 0; i < names.size(); i++) properties.put(names.get(i), types[i]);
        return Map.of("type", "object", "properties", properties, "required", names, "additionalProperties", false);
    }

    private static Verdict parse(JsonNode v) {
        return new Verdict(accused(v.path("worst")), accused(v.path("feeder")), accused(v.path("tried")), line(v.path("outro")));
    }

    private static Accused accused(JsonNode a) {
        List<String> evidence = new ArrayList<>();
        for (JsonNode id : a.path("evidence")) evidence.add(id.asText("").replaceAll("[\\[\\]\\s]", ""));
        return new Accused(a.path("champion").asText(""), evidence, line(a.path("line")));
    }

    private static RoastDto.Line line(JsonNode l) {
        return new RoastDto.Line(l.path("en").asText("").strip(), l.path("zh").asText("").strip());
    }

    /** Put braces around champion names the model wrote without them or with one missing, so the page can translate them too. */
    static Verdict withPlaceholders(Verdict v, MatchFacts facts) {
        return new Verdict(withPlaceholders(v.worst(), facts), withPlaceholders(v.feeder(), facts),
                withPlaceholders(v.tried(), facts), withPlaceholders(v.outro(), facts));
    }

    private static Accused withPlaceholders(Accused a, MatchFacts facts) {
        return new Accused(a.champion(), a.evidence(), withPlaceholders(a.line(), facts));
    }

    private static RoastDto.Line withPlaceholders(RoastDto.Line line, MatchFacts facts) {
        String en = line.en();
        String zh = line.zh();
        for (MatchFacts.Player p : facts.players()) {
            // With both braces, one or none, but not part of a longer word (Vi in Viktor)
            String plain = "(?<![A-Za-z])\\{?" + java.util.regex.Pattern.quote(p.champion()) + "(?![A-Za-z])}?";
            en = en.replaceAll(plain, "{" + p.champion() + "}");
            zh = zh.replaceAll(plain, "{" + p.champion() + "}");
        }
        return new RoastDto.Line(en, zh);
    }

    private static RoastDto toDto(Verdict v, MatchFacts facts, int teamId, List<String> steps) {
        MatchFacts.Player worst = facts.onTeam(teamId, v.worst().champion()).orElseThrow();
        MatchFacts.Player feeder = facts.onTeam(teamId, v.feeder().champion()).orElseThrow();
        MatchFacts.Player tried = facts.onTeam(teamId, v.tried().champion()).orElseThrow();
        return new RoastDto(facts.matchId(), teamId, worst.win(), "ai",
                RuleVerdict.pick(facts, worst, v.worst().line(), true, false),
                feeder.deaths() < RuleVerdict.MIN_FEEDER_DEATHS ? null
                        : RuleVerdict.pick(facts, feeder, v.feeder().line(), false, true),
                RuleVerdict.pick(facts, tried, v.tried().line(), false, false),
                v.outro(), List.copyOf(steps));
    }
}
