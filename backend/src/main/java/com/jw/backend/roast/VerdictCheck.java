package com.jw.backend.roast;

import com.jw.backend.roast.MatchFacts.Player;

import java.util.*;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the agent's verdict against what it was actually told, before anyone sees it: the
 * accused must be on the team and a believable pick, the evidence must exist and be about them,
 * and every number in a line must come from a fact about that champion (for the outro: about the team).
 */
final class VerdictCheck {

    /** The blamed player must be among this many the rules blame most. */
    private static final int WORST_WITHIN = 3;
    private static final int MAX_EN = 240;
    private static final int MAX_ZH = 120;
    /** Charges and the evidence label have one line on the case report. */
    private static final int MAX_NOTE_EN = 70;
    private static final int MAX_NOTE_ZH = 24;

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");
    private static final Pattern CLOCK = Pattern.compile("\\d{1,2}:\\d{2}");
    /** "1v9": how players say someone had to win alone. Not a statistic. */
    private static final Pattern ONE_VS_NINE = Pattern.compile("(?i)1 ?(?:v|vs|打) ?9");
    private static final Pattern NUMBER = Pattern.compile("(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kK]\\b|万|千)?");
    // Written-out numbers would slip past the number check, so the agent has to use digits
    private static final Pattern EN_WORDS = Pattern.compile(
            "\\b(three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen"
                    + "|eighteen|nineteen|twenty|thirty|forty|fifty|hundred|thousand)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ZH_WORDS = Pattern.compile("[二两三四五六七八九十百千]+(?:杀|死|助攻|次|分钟|个人头|点伤害)");

    /** Multikills are names, not counts: "五杀" isn't 5 kills. They must be in the facts too. */
    private static final Map<String, Pattern> MULTI_KILLS = Map.of(
            "triple kill", Pattern.compile("(?i)triple(?: ?kills?)?|[三3]连?杀(?!\\d)"),
            "quadra kill", Pattern.compile("(?i)quadra(?: ?kills?)?|四连?杀"),
            "penta kill", Pattern.compile("(?i)penta(?: ?kills?)?|五连?杀"));

    /** What a number in a line claims to be, how facts about the player state it, and their own total. */
    private record Claim(String what, Pattern inLine, Pattern inFacts, ToIntFunction<Player> total) {}

    private static final List<Claim> CLAIMS = List.of(
            new Claim("kills", Pattern.compile("(\\d+) (?:\\w+ )?kills\\b|(\\d+)(?:杀|个人头)"),
                    Pattern.compile("took part in (\\d+) kills|killed \\w+ (\\d+) times|\\((\\d+) of them solo|Kills: (\\d+)"), Player::kills),
            new Claim("deaths", Pattern.compile("(\\d+) (?:\\w+ )?deaths\\b|died (\\d+) times|(\\d+)死|死了?(\\d+)次"),
                    Pattern.compile("killed \\w+ (\\d+) times|(\\d+) before 10 minutes|(\\d+) between 10|(\\d+) after 20"), Player::deaths),
            new Claim("assists", Pattern.compile("(\\d+) assists\\b|(\\d+)个?助攻"), Pattern.compile("(?!)"), Player::assists));
    private static final Pattern NEXT_GAME = Pattern.compile("(?i)next (?:game|match|time|one)|下(?:一)?(?:把|局|次|盘)");
    private static final Pattern EVIDENCE = Pattern.compile("\\d[\\d.,]*[kK%]?(?::\\d[\\d.,]*[kK%]?)?");
    private static final Pattern SCORE = Pattern.compile("\\d+/\\d+/\\d+");

    record Accused(String champion, List<String> evidence) {}

    /** Who gets which line, decided by the agent. */
    record Picks(Accused worst, Accused feeder, Accused tried) {}

    /** The jokes and the case report, written once the picks are settled. */
    record Lines(RoastDto.Line worst, RoastDto.Line feeder, RoastDto.Line tried, RoastDto.Line outro,
                 RoastDto.Line worstCharge, RoastDto.Line feederCharge, RoastDto.Line triedCharge, RoastDto.Evidence evidence) {}

    private VerdictCheck() {}

    /** Everything wrong with the picks, worded for the agent; empty if they hold up. */
    static List<String> pickProblems(Picks v, MatchFacts facts, int teamId, FactBook book, RuleVerdict rules) {
        List<String> problems = new ArrayList<>();
        Player worst = facts.onTeam(teamId, v.worst().champion()).orElse(null);
        Player feeder = facts.onTeam(teamId, v.feeder().champion()).orElse(null);
        Player tried = facts.onTeam(teamId, v.tried().champion()).orElse(null);
        if (worst == null || feeder == null || tried == null) {
            return List.of("worst, feeder and tried must all be champions on the accused team.");
        }
        if (worst == feeder || worst == tried || feeder == tried) {
            return List.of("worst, feeder and tried must be 3 different champions.");
        }
        if (rules.rank(worst) > WORST_WITHIN) {
            problems.add(worst.champion() + " is not a believable worst player: compared with their lane opponent and team, others did clearly worse.");
        }
        if (rules.rank(tried) == 1) {
            problems.add(tried.champion() + " can't be the one who tried: by the stats they did worst on the team.");
        }
        List<Player> feeders = RuleVerdict.feeders(facts, worst);
        if (!feeders.contains(feeder)) {
            problems.add("feeder has to be " + String.join(" or ", feeders.stream().map(Player::champion).toList())
                    + ": the most deaths apart from the worst player, and not the team's top killer.");
        }
        checkEvidence(v.worst(), book, true, problems);
        checkEvidence(v.feeder(), book, false, problems);
        checkEvidence(v.tried(), book, false, problems);
        return problems;
    }

    /** Everything wrong with the jokes, worded for the writer; empty if they hold up. */
    static List<String> lineProblems(Lines v, Picks picks, MatchFacts facts, int teamId, FactBook book) {
        List<String> problems = new ArrayList<>();
        checkPlayerLine("worst", v.worst(), picks.worst(), facts, teamId, book, problems);
        checkPlayerLine("feeder", v.feeder(), picks.feeder(), facts, teamId, book, problems);
        checkPlayerLine("tried", v.tried(), picks.tried(), facts, teamId, book, problems);
        checkPlayerLine("worst_charge", v.worstCharge(), picks.worst(), facts, teamId, book, problems);
        checkPlayerLine("feeder_charge", v.feederCharge(), picks.feeder(), facts, teamId, book, problems);
        checkPlayerLine("tried_charge", v.triedCharge(), picks.tried(), facts, teamId, book, problems);
        checkLine("outro", v.outro(), book.closing(), facts, problems);
        checkLine("evidence label", v.evidence().label(), book.closing(), facts, problems);
        checkLength("worst_charge", v.worstCharge(), problems);
        checkLength("feeder_charge", v.feederCharge(), problems);
        checkLength("tried_charge", v.triedCharge(), problems);
        checkLength("evidence label", v.evidence().label(), problems);
        // The outro's own numbers were checked above, so matching it is enough
        String value = v.evidence().value();
        List<String> outro = List.of(v.outro().en());
        if (!EVIDENCE.matcher(value).matches()) {
            problems.add("The evidence value has to be just a number like 14 or a comparison like 38:29.");
        } else if (!unsupportedNumbers(value, outro).isEmpty() && !unsupportedNumbers(value.replace(':', ' '), outro).isEmpty()) {
            problems.add("The evidence value " + value + " has to be the number in the outro.");
        }
        for (String text : List.of(v.outro().en(), v.outro().zh())) {
            if (NEXT_GAME.matcher(text).find()) problems.add("The outro must be about this game. Teammates are random, so there is no next game with them.");
            if (!text.matches("(?s).*\\d.*")) problems.add("The outro needs a number from the facts for the outro.");
        }
        return problems;
    }

    private static void checkLength(String field, RoastDto.Line note, List<String> problems) {
        if (note.en().length() > MAX_NOTE_EN || note.zh().length() > MAX_NOTE_ZH) {
            problems.add("The " + field + " is too long: at most " + MAX_NOTE_EN + " characters in en and " + MAX_NOTE_ZH + " in zh.");
        }
    }

    private static void checkPlayerLine(String field, RoastDto.Line line, Accused pick, MatchFacts facts, int teamId,
                                        FactBook book, List<String> problems) {
        checkLine(field, line, book.textsAbout(pick.champion()), facts, problems);
        checkClaims(field, line, facts.onTeam(teamId, pick.champion()).orElseThrow(), book, problems);
    }

    private static void checkEvidence(Accused a, FactBook book, boolean mustLookUp, List<String> problems) {
        boolean lookedUp = false;
        for (String id : a.evidence()) {
            FactBook.Fact f = book.get(id);
            if (f == null) {
                problems.add("Evidence " + id + " for " + a.champion() + " doesn't exist.");
            } else if (!f.champions().contains(a.champion())) {
                problems.add("Evidence " + id + " isn't about " + a.champion() + ".");
            } else {
                lookedUp |= f.lookedUp();
            }
        }
        if (a.evidence().isEmpty()) {
            problems.add("Cite evidence for " + a.champion() + ".");
        } else if (mustLookUp && !lookedUp) {
            problems.add("Cite at least 1 fact from a tool call for " + a.champion() + ", not only the summary.");
        }
    }

    /** "3 kills" has to be this player's kills, not just any 3 from the facts. */
    private static void checkClaims(String where, RoastDto.Line line, Player p, FactBook book, List<String> problems) {
        List<String> facts = book.textsAbout(p.champion());
        for (String raw : List.of(line.en(), line.zh())) {
            String text = withoutMultiKills(raw, facts);
            Matcher score = SCORE.matcher(text);
            while (score.find()) {
                if (facts.stream().noneMatch(f -> f.contains(score.group()))) {
                    problems.add("The score " + score.group() + " in the " + where + " line is wrong.");
                }
            }
            for (Claim claim : CLAIMS) {
                Set<Integer> allowed = new HashSet<>(Set.of(claim.total().applyAsInt(p)));
                facts.forEach(f -> allowed.addAll(numbers(claim.inFacts(), f)));
                for (int n : numbers(claim.inLine(), text)) {
                    if (!allowed.contains(n)) {
                        problems.add("The " + where + " line says " + n + " " + claim.what() + ", but " + p.champion()
                                + " had " + claim.total().applyAsInt(p) + ".");
                    }
                }
            }
        }
    }

    private static String withoutMultiKills(String text, List<String> sources) {
        for (Map.Entry<String, Pattern> e : MULTI_KILLS.entrySet()) {
            if (sources.stream().anyMatch(s -> s.contains(e.getKey()))) text = e.getValue().matcher(text).replaceAll(" ");
        }
        return text;
    }

    /** The number each match of the pattern captured. */
    private static List<Integer> numbers(Pattern pattern, String text) {
        List<Integer> found = new ArrayList<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) if (m.group(g) != null) found.add(Integer.parseInt(m.group(g)));
        }
        return found;
    }

    private static void checkLine(String field, RoastDto.Line line, List<String> sources, MatchFacts facts, List<String> problems) {
        checkText(field + " (English)", line.en(), MAX_EN, EN_WORDS, sources, facts, problems);
        checkText(field + " (Chinese)", line.zh(), MAX_ZH, ZH_WORDS, sources, facts, problems);
    }

    private static void checkText(String where, String text, int max, Pattern numberWords, List<String> sources,
                                  MatchFacts facts, List<String> problems) {
        if (text == null || text.isBlank()) {
            problems.add("The " + where + " line is empty.");
            return;
        }
        if (text.length() > max) problems.add("The " + where + " line is too long, keep it under " + max + " characters.");
        Matcher placeholders = PLACEHOLDER.matcher(text);
        while (placeholders.find()) {
            String champion = placeholders.group(1);
            if (facts.players().stream().noneMatch(p -> p.champion().equals(champion))) {
                problems.add("The " + where + " line names {" + champion + "}, who isn't in this match.");
            }
        }
        if (PLACEHOLDER.matcher(text).replaceAll("").matches("(?s).*[{}].*")) {
            problems.add("The " + where + " line has a stray curly brace.");
        }
        for (String kind : MULTI_KILLS.keySet()) {
            if (kind.equals("triple kill") && !text.contains("三") && !text.toLowerCase().contains("triple")) continue;
            if (MULTI_KILLS.get(kind).matcher(text).find() && sources.stream().noneMatch(s -> s.contains(kind))) {
                problems.add("The " + where + " line mentions a " + kind + " that isn't in the facts.");
            }
        }
        if (numberWords.matcher(withoutMultiKills(text, sources)).find()) problems.add("Write numbers as digits in the " + where + " line.");
        for (String number : unsupportedNumbers(ONE_VS_NINE.matcher(PLACEHOLDER.matcher(text).replaceAll(" ")).replaceAll(" "), sources)) {
            problems.add("The number " + number + " in the " + where + " line isn't in any fact " + (where.startsWith("outro") ? "for the outro." : "about that champion."));
        }
    }

    /**
     * Numbers in the text that no source mentions. "20.5k" matches 20544. A plain 1 is let
     * through as a figure of speech.
     */
    static List<String> unsupportedNumbers(String text, List<String> sources) {
        Set<String> clocks = new HashSet<>();
        Set<Double> known = new HashSet<>();
        for (String s : sources) {
            Matcher c = CLOCK.matcher(s);
            while (c.find()) clocks.add(c.group());
            Matcher n = NUMBER.matcher(CLOCK.matcher(s).replaceAll(" "));
            while (n.find()) known.add(Double.parseDouble(n.group(1).replace(",", "")));
        }
        List<String> unsupported = new ArrayList<>();
        Matcher c = CLOCK.matcher(text);
        while (c.find()) if (!clocks.contains(c.group())) unsupported.add(c.group());
        Matcher n = NUMBER.matcher(CLOCK.matcher(text).replaceAll(" "));
        while (n.find()) {
            String digits = n.group(1).replace(",", "");
            int decimals = digits.contains(".") ? digits.length() - digits.indexOf('.') - 1 : 0;
            double unit = n.group(2) == null ? 1 : "万".equals(n.group(2)) ? 10_000 : 1_000;
            double value = Double.parseDouble(digits) * unit;
            // "20k" may round 20544 either way; plain numbers must match exactly
            double slack = unit == 1 ? 0 : unit / Math.pow(10, decimals);
            if (value != 1 && known.stream().noneMatch(k -> Math.abs(k - value) <= slack)) {
                unsupported.add(n.group().trim());
            }
        }
        return unsupported;
    }
}
