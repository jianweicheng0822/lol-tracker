package com.jw.backend.roast;

import com.jw.backend.roast.MatchFacts.Player;
import com.jw.backend.roast.RoastDto.*;

import java.util.*;

/**
 * Picks the worst player, the feeder and the one who tried from the stats alone. It is the
 * fallback when the AI agent can't be used, and the yardstick the agent's pick is checked against.
 *
 * <p>Players are compared with their lane opponent, so a support isn't blamed for low damage.</p>
 */
final class RuleVerdict {

    static final int MIN_FEEDER_DEATHS = 5;

    private final MatchFacts facts;
    private final List<Player> byBadness;
    final Player worst;
    /** Null when nobody else died enough. */
    final Player feeder;
    final Player tried;

    RuleVerdict(MatchFacts facts, int teamId) {
        this.facts = facts;
        this.byBadness = facts.team(teamId).stream()
                .sorted(Comparator.comparingDouble((Player p) -> badness(facts, p)).reversed()).toList();
        this.worst = byBadness.get(0);
        this.feeder = feeders(facts, worst).stream().max(Comparator.comparingInt(Player::deaths))
                .filter(p -> p.deaths() >= MIN_FEEDER_DEATHS).orElse(null);
        this.tried = byBadness.reversed().stream().filter(p -> p != worst && p != feeder).findFirst().orElseThrow();
    }

    /**
     * Who can be called the feeder next to this worst player: the most deaths, or 1 less. The
     * player with the most kills on the team is left out when someone else qualifies.
     */
    static List<Player> feeders(MatchFacts facts, Player worst) {
        List<Player> team = facts.team(worst.teamId());
        int mostDeaths = team.stream().filter(p -> p != worst).mapToInt(Player::deaths).max().orElse(0);
        int mostKills = team.stream().mapToInt(Player::kills).max().orElse(0);
        List<Player> candidates = team.stream().filter(p -> p != worst && p.deaths() >= mostDeaths - 1).toList();
        List<Player> withoutTopKiller = candidates.stream().filter(p -> p.kills() < mostKills).toList();
        return withoutTopKiller.isEmpty() ? candidates : withoutTopKiller;
    }

    /** Higher is worse. Zero is about average for the team. */
    static double badness(MatchFacts facts, Player p) {
        List<Player> team = facts.team(p.teamId());
        int teamDeaths = Math.max(1, team.stream().mapToInt(Player::deaths).sum());
        double avgKp = team.stream().mapToInt(facts::killParticipation).average().orElse(0);

        double score = 3.0 * ((double) p.deaths() / teamDeaths - 0.2);
        score += 1.5 * (avgKp - facts.killParticipation(p)) / 100;
        Optional<Player> opponent = facts.laneOpponent(p);
        if (opponent.isPresent()) {
            Player o = opponent.get();
            score += 1.5 * behind(p.gold(), o.gold());
            score += (p.isSupport() ? 0.2 : 1.0) * behind(p.damage(), o.damage());
            if (p.isSupport()) score += 0.5 * behind(p.vision(), o.vision());
        }
        return score;
    }

    /** How far mine is behind theirs, from -1 (far ahead) to 1 (nothing at all). */
    private static double behind(int mine, int theirs) {
        if (theirs <= 0) return 0;
        return Math.max(-1, 1 - (double) mine / theirs);
    }

    /** 1 for the player the rules blame, 5 for the one they'd blame last. */
    int rank(Player p) {
        return byBadness.indexOf(p) + 1;
    }

    /** The stat that looks worst for this player next to their lane opponent. */
    static Compare compare(MatchFacts facts, Player p) {
        Player o = facts.laneOpponent(p).orElse(null);
        if (o == null) return null;
        double damage = p.isSupport() ? -1 : behind(p.damage(), o.damage());
        double gold = behind(p.gold(), o.gold());
        double deaths = p.deaths() == 0 ? -1 : 1 - (double) o.deaths() / p.deaths();
        if (deaths > damage && deaths > gold) return new Compare("deaths", o.champion(), p.deaths(), o.deaths());
        if (damage >= gold) return new Compare("damage", o.champion(), p.damage(), o.damage());
        return new Compare("gold", o.champion(), p.gold(), o.gold());
    }

    static Pick pick(MatchFacts facts, Player p, Line line, Line charge, boolean withCompare, boolean withDeaths) {
        return new Pick(p.champion(), p.kills(), p.deaths(), p.assists(), facts.killParticipation(p), line, charge,
                withCompare ? compare(facts, p) : null, withDeaths ? deathLog(facts, p) : List.of());
    }

    private static List<Death> deathLog(MatchFacts facts, Player p) {
        return facts.deathsOf(p).stream()
                .map(k -> new Death(k.second(), facts.byId(k.killerId()).map(Player::champion).orElse(null),
                        k.assistIds().stream().flatMap(id -> facts.byId(id).stream()).map(Player::champion).toList(), k.x(), k.y()))
                .toList();
    }

    RoastDto toDto() {
        boolean win = worst.win();
        // The same match always gets the same lines
        int variant = Math.floorMod(facts.matchId().hashCode(), 2);
        return new RoastDto(facts.matchId(), worst.teamId(), win, "rules",
                pick(facts, worst, worstLine(win, variant), null, true, false),
                feeder == null ? null : pick(facts, feeder, feederLine(variant), null, false, true),
                pick(facts, tried, triedLine(win, variant), null, false, false),
                outro(win), evidence(win), List.of());
    }

    private Line worstLine(boolean win, int variant) {
        String kda = worst.kills() + "/" + worst.deaths() + "/" + worst.assists();
        String me = "{" + worst.champion() + "}";
        if (win) {
            return new Line(me + ", " + kda + " and you still won. Buy your team dinner.",
                    me + "，" + kda + "还赢了。今晚这顿饭，你请。");
        }
        return variant == 0
                ? new Line(me + ", " + kda + ". Be honest, were you playing with one hand?",
                        me + "，" + kda + "。说实话，你是不是单手在玩？")
                : new Line(me + ", " + kda + ". The enemy team says thanks, same time tomorrow?",
                        me + "，" + kda + "。对面托我问一句，明天还来吗？");
    }

    private Line feederLine(int variant) {
        String me = "{" + feeder.champion() + "}";
        String killer = facts.topKiller(feeder).map(p -> "{" + p.champion() + "}").orElse(null);
        return variant == 0 && killer != null
                ? new Line(me + ", you died " + feeder.deaths() + " times. " + killer + " was happier to see you than any minion.",
                        me + "死了" + feeder.deaths() + "次。" + killer + "看见你，比看见小兵还亲。")
                : new Line(me + ", " + feeder.deaths() + " deaths. Did you ever see this game in color?",
                        me + "死了" + feeder.deaths() + "次。这局你看过彩色的画面吗？");
    }

    private Line triedLine(boolean win, int variant) {
        String me = "{" + tried.champion() + "}";
        int kp = facts.killParticipation(tried);
        if (win) {
            return new Line(me + ", in on " + kp + "% of the kills. How's your back after carrying them?",
                    me + "，全队" + kp + "%的人头都有你。背了他们一局，腰还好吗？");
        }
        return variant == 0
                ? new Line(me + ", in on " + kp + "% of the kills and still a loss. Bro, stop carrying these people.",
                        me + "，全队" + kp + "%的人头都有你，还是输了。兄弟，这帮人你真带不动。")
                : new Line(me + ", in on " + kp + "% of the kills. This one's not on you. Go get some rest.",
                        me + "，全队" + kp + "%的人头都有你。这局真不怪你，早点睡吧。");
    }

    /** Something the other lines didn't say: the towers when we took none, otherwise the score. */
    private Line outro(boolean win) {
        int teamId = worst.teamId();
        int enemy = teamId == 100 ? 200 : 100;
        int ours = facts.teamKills(teamId);
        int theirs = facts.teamKills(enemy);
        if (win) {
            return new Line(ours + " to " + theirs + ". A win is a win. Nobody ask how.", ours + "比" + theirs + "。赢了就行，过程谁也别问。");
        }
        if (tookNoTowers()) {
            int towersLost = facts.taken(enemy, "tower").orElse(0);
            return new Line("Towers: 0 to " + towersLost + ". Theirs still look brand new.", "塔0比" + towersLost + "。对面的塔，跟新的一样。");
        }
        return new Line(ours + " to " + theirs + ". Looks like the first quarter of a basketball game.",
                ours + "比" + theirs + "。不知道的还以为是篮球第一节。");
    }

    private Evidence evidence(boolean win) {
        int teamId = worst.teamId();
        int enemy = teamId == 100 ? 200 : 100;
        return !win && tookNoTowers()
                ? new Evidence(new Line("Towers", "推塔比"), "0:" + facts.taken(enemy, "tower").orElse(0))
                : new Evidence(new Line("Kills", "人头比"), facts.teamKills(teamId) + ":" + facts.teamKills(enemy));
    }

    private boolean tookNoTowers() {
        int enemy = worst.teamId() == 100 ? 200 : 100;
        return facts.taken(enemy, "tower").orElse(0) > 0 && facts.taken(worst.teamId(), "tower").orElse(1) == 0;
    }
}
