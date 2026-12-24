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
 * Writes the jokes once {@link RoastAgent} has decided who gets them. A stronger and more expensive
 * model than the investigation uses: the cheap one finds the culprit but isn't funny. One call per
 * match, and one more if {@link VerdictCheck} turns the lines down.
 */
@Service
public class RoastWriter {

    private static final Logger log = LoggerFactory.getLogger(RoastWriter.class);

    /** Lines take about 800 tokens; this bounds the price of a call that rambles. */
    private static final int MAX_OUTPUT_TOKENS = 2_500;

    /**
     * Examples in the style the site's owner picked. Each match is shown one set: the model leans
     * on whatever example it sees, so fixed ones would give every match the same jokes.
     */
    static final List<String> EXAMPLES = List.of(
            """
            worst: "{Lux}, there really was a monster in mid this game. Shame it was on the other team." / "{Lux}，这局中路确实有个大爹。可惜在对面。"
            feeder: "{Leona}, you died all the way from bot lane to our front door. Were you here to fight or to see the map?" / "{Leona}，从下路一路死到自己家门口。你是来打团的，还是来逛地图的？"
            tried: "{Vi}, you made 1 mistake this game: queueing up with us." / "{Vi}，你这局唯一的失误，就是排到了我们。\"""",
            """
            worst: "{Jinx}, {Zed} got you 6 times. Once is an accident. 6 is a relationship." / "{Jinx}，被{Zed}杀了6次。一次是意外，6次是感情。"
            feeder: "{Thresh}, all 8 deaths to {Draven}. So who was hooking who?" / "{Thresh}，8次全死在{Draven}手里。你这钩子，到底是谁钩谁？"
            tried: "{Ahri}, you couldn't carry as fast as they could feed." / "{Ahri}，你carry的速度，赶不上队友送的速度。\"""",
            """
            worst: "{Yone}, your best play this game was getting {Vi} on your team." / "{Yone}，你这局最正确的操作，是跟{Vi}排到一队。"
            feeder: "{Nasus}, the first 9 times they came as a group. For the 10th, {Darius} didn't even bother to call." / "{Nasus}，前9次，对面都是组团来抓你。第10次，{Darius}懒得叫人了。"
            tried: "{Lux}, in on 8 kills in 15 minutes. Then the team took over. The end." / "{Lux}，前15分钟你参与了8个人头。然后队友接手了，然后就没有然后了。\"""");

    static final List<String> OUTRO_EXAMPLES = List.of(
            "\"Towers: 0 to 9. 31 minutes, and theirs still have the stickers on.\" / \"塔0比9。打了31分钟，对面的塔出厂什么样，现在还什么样。\"",
            "\"12 to 29. You'd think it was the first quarter of a basketball game.\" / \"12比29。不知道的还以为是篮球第一节。\"",
            "\"5 players, 14 minutes dead. We lost, but at least everyone got some sleep.\" / \"五个人加起来躺了14分钟。输是输了，觉睡够了。\"",
            "\"At 8:15 we were ahead, 5 to 4. Take a screenshot, it never happened again.\" / \"8:15，我们5比4领先。截个图吧，这是全场最后一次。\"",
            "\"28 to 30 in kills. 2 to 9 in towers. Everyone was so busy fighting, nobody remembered the towers.\" / \"人头28比30，塔2比9。光顾着打架，忘了要推塔。\"");

    static final String INSTRUCTIONS = """
            You are the announcer of a comedy show about League of Legends. The verdict on one team is already in: \
            worst dragged the team down (or got carried, after a win), feeder died the most, tried did their job best. \
            Write the lines that roast them out loud.

            THE CASE REPORT
            The show opens with the team as suspects in a police lineup and ends with a case report on screen. For it, write:
            - worst_charge, feeder_charge and tried_charge: what the report says about each. worst is the culprit, feeder the \
            accomplice, tried is found innocent and released. Written like a deadpan police note, not spoken to the player, \
            without their name: under 9 words in en, under 16 characters in zh, no full stop at the end. Name 1 concrete thing \
            from this game, for example "Solo killed in the river by a support" / "在河道被对面辅助单杀", or for tried \
            "31 control wards, saw it all coming" / "买了31个真眼，没用上". Prefer a fact the spoken line didn't use. For worst and feeder it must be \
            something that went wrong, never something good like buying wards. The report already shows the words culprit, \
            accomplice and released, so don't write them (no 无罪释放).
            - evidence: the number your outro is about. value is only the number, with this team first when it is a \
            comparison (38:29); label says what it counts in 1 to 4 words ("Kills" / "人头比", "Minutes spent dead" / "全队躺了几分钟").

            THE LINES
            - You are the friend in the voice chat who teases everyone after the game. Talk straight to the player as \
            "you" (你), the way friends rib each other: cheeky, warm, never a report. Short sentences. Rhetorical \
            questions are great.
            - They are read aloud over a drum roll and big pictures. Under 25 words in en, under 40 characters in zh. \
            Set it up in one short sentence, then turn it around in the last few words. The turn is the joke; nothing comes after it.
            - At most 1 number, and only if the joke needs it. A small number people can feel (11 deaths, 75%) beats a big \
            one: never read out damage or gold like 10484. A line that lists stats is a report, and a report is a failure.
            - Each joke must be about what this player did in this game, and someone who hears only this line must get it \
            at once. Good targets: where and to whom they died, how the lane opponent did, who they were teamed with, how \
            little anyone noticed them, what they still had in their bag at the end (a Doran's ring at 26 minutes!), \
            control wards nobody bought. Use a different kind of fact for each player. No riddles, no abstract metaphors.
            - Fill ideas first: for worst, feeder, tried and outro, 3 different jokes each, in Chinese. Then use the one \
            friends would laugh at most. Use a different kind of joke for each player.
            - tried must be as funny as worst. The joke is how unfair it was: they did the work, the team wasted it (or, \
            after a win, got a free ride). Plain praise (你尽力了, 你都到了) is a failure.
            - outro closes the show with something nobody has mentioned yet. Pick the 1 fact under FOR THE OUTRO ONLY \
            that is the most absurd or has the biggest contrast, say it with its numbers, then add 1 short joke about it. \
            It is about the whole team and this game only: no summary of the earlier jokes, and never a next game, a ban \
            or advice, because teammates are random and won't meet again.
            - zh is not a translation of en, it is how Chinese players tease each other on voice: plain spoken words, \
            short. Never use stiff written words such as 目标, 阵亡, 倒下, 参与率, 参团率, 舒适区, 主场 or 集锦. \
            Say 上路, 中路, 下路, 打野 and 辅助 for the roles.
            - The examples you get with the match show the tone. Write your own jokes, don't reuse them. Avoid worn-out \
            comparisons: punch cards, loyalty cards, frequent flyers, deliveries, buffets, revolving doors, cooking, bank \
            statements, "happier to see you than minions".
            - Roast the play, never the person: no insults about intelligence, identity, health or real life, no \
            swearing, no telling anyone to quit or uninstall.
            - Never invent anything the facts don't say: no missed skill shots, no wards except the control wards in the facts, no chat messages. \
            Say "solo kill" (单杀) only when the fact says solo. Vision score is a score, not a number of wards.
            - Every number must come from a fact about that champion (in the outro: from FOR THE OUTRO ONLY), copied exactly or shortened like 20.5k. \
            Write numbers as digits. Do not calculate new numbers.
            - Always write every champion's name as a placeholder in curly braces, spelled exactly as given: {MonkeyKing}.
            """;

    private final ResponsesClient client;
    private final ObjectMapper objectMapper;
    private final String model;

    public RoastWriter(ResponsesClient client, ObjectMapper objectMapper,
                       @Value("${roast.writer-model:gpt-6.3-astra}") String model) {
        this.client = client;
        this.objectMapper = objectMapper;
        this.model = model;
    }

    /** @param lines null when the writer failed; the tokens were spent either way */
    record Result(Lines lines, int inputTokens, int outputTokens) {}

    /** @param deadline no new call starts after this (epoch milliseconds) */
    Result write(MatchFacts facts, int teamId, Picks picks, FactBook book, RoastTools tools, long deadline) {
        List<Object> input = new ArrayList<>();
        input.add(Map.of("role", "user", "content", brief(facts, picks, tools)));
        int inputTokens = 0;
        int outputTokens = 0;
        try {
            for (int attempt = 0; attempt < 2 && System.currentTimeMillis() < deadline; attempt++) {
                JsonNode response = client.create(request(input));
                inputTokens += response.path("usage").path("input_tokens").asInt(0);
                outputTokens += response.path("usage").path("output_tokens").asInt(0);
                if (!"completed".equals(response.path("status").asText(""))) {
                    log.warn("Roast writer stopped for {}: response {}", facts.matchId(), response.path("status").asText(""));
                    break;
                }
                String text = RoastAgent.text(response);
                List<String> problems;
                Lines lines = null;
                try {
                    lines = parse(objectMapper.readTree(text), facts);
                    problems = VerdictCheck.lineProblems(lines, picks, facts, teamId, book);
                } catch (RuntimeException e) {
                    problems = List.of("The answer wasn't valid JSON of the required shape.");
                }
                if (problems.isEmpty()) return new Result(lines, inputTokens, outputTokens);
                log.info("Roast lines for {} rejected: {}", facts.matchId(), problems);
                input.add(Map.of("role", "assistant", "content", text));
                input.add(Map.of("role", "user", "content",
                        "Fix these problems, keep the lines that had none, and answer again:\n- " + String.join("\n- ", problems)));
            }
        } catch (RuntimeException e) {
            log.warn("Roast writer failed for {}: {}", facts.matchId(), e.getMessage());
        }
        return new Result(null, inputTokens, outputTokens);
    }

    /** Everything the writer may joke about. The lookups are run here, so it never depends on what the agent looked at. */
    private static String brief(MatchFacts facts, Picks picks, RoastTools tools) {
        int variant = facts.matchId().hashCode();
        String worst = picks.worst().champion();
        String feeder = picks.feeder().champion();
        String tried = picks.tried().champion();
        return String.join("\n",
                tools.overview(),
                "", "WORST: " + worst, tools.run("compare_lane", worst), tools.run("get_deaths", worst), tools.run("get_extras", worst),
                "", "FEEDER: " + feeder, tools.run("get_deaths", feeder), tools.run("get_extras", feeder),
                "", "TRIED: " + tried, tools.run("compare_lane", tried), tools.run("get_early_impact", tried), tools.run("get_extras", tried),
                "", "THE TONE, from other games (don't copy these jokes):",
                EXAMPLES.get(Math.floorMod(variant, EXAMPLES.size())),
                "outro: " + OUTRO_EXAMPLES.get(Math.floorMod(variant / 7, OUTRO_EXAMPLES.size())));
    }

    private Map<String, Object> request(List<Object> input) {
        Map<String, Object> text = Map.of("type", "string");
        Map<String, Object> line = RoastAgent.object(List.of("en", "zh"), text, text);
        Map<String, Object> evidence = RoastAgent.object(List.of("label", "value"), line, text);
        // Ideas come first so the model drafts before it commits; only the final lines are used
        Map<String, Object> ideas = Map.of("type", "array", "items", text);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("model", model);
        request.put("instructions", INSTRUCTIONS);
        request.put("input", input);
        request.put("reasoning", Map.of("effort", "low"));
        request.put("max_output_tokens", MAX_OUTPUT_TOKENS);
        request.put("store", false);
        request.put("text", Map.of("format", Map.of("type", "json_schema", "name", "lines", "strict", true, "schema",
                RoastAgent.object(List.of("ideas", "worst", "feeder", "tried", "outro", "worst_charge", "feeder_charge", "tried_charge", "evidence"),
                        ideas, line, line, line, line, line, line, line, evidence))));
        return request;
    }

    private static Lines parse(JsonNode v, MatchFacts facts) {
        return new Lines(line(v.path("worst"), facts), line(v.path("feeder"), facts), line(v.path("tried"), facts), line(v.path("outro"), facts),
                line(v.path("worst_charge"), facts), line(v.path("feeder_charge"), facts), line(v.path("tried_charge"), facts),
                new RoastDto.Evidence(line(v.path("evidence").path("label"), facts),
                        v.path("evidence").path("value").asText("").replaceAll("\\s", "").replace('：', ':')));
    }

    private static RoastDto.Line line(JsonNode l, MatchFacts facts) {
        return withPlaceholders(new RoastDto.Line(l.path("en").asText("").strip(), l.path("zh").asText("").strip()), facts);
    }

    /** Put braces around champion names the model wrote without them or with one missing, so the page can translate them too. */
    static RoastDto.Line withPlaceholders(RoastDto.Line line, MatchFacts facts) {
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
}
