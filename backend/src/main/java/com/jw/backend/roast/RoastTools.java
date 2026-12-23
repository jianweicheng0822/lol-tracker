package com.jw.backend.roast;

import com.jw.backend.roast.MatchFacts.*;

import java.util.*;

/**
 * What the agent can look up about the team it's judging. Each tool returns lines of facts from
 * the match data; nothing here reaches outside the match.
 */
final class RoastTools {

    private final MatchFacts facts;
    private final int teamId;
    private final FactBook book;
    private final List<String> champions;

    RoastTools(MatchFacts facts, int teamId, FactBook book) {
        this.facts = facts;
        this.teamId = teamId;
        this.book = book;
        this.champions = facts.team(teamId).stream().map(Player::champion).toList();
    }

    /** The opening summary: the result and one line per player. */
    String overview() {
        List<String> lines = new ArrayList<>();
        boolean win = facts.team(teamId).get(0).win();
        lines.add(book.add(false, "The accused team " + (win ? "won" : "lost") + " after " + facts.durationMin()
                + " minutes. Kills: " + facts.teamKills(teamId) + " for them, " + facts.teamKills(enemyTeam()) + " for the enemy."));
        lines.add("ACCUSED TEAM:");
        facts.team(teamId).forEach(p -> lines.add(playerLine(p)));
        lines.add("ENEMY TEAM:");
        facts.team(enemyTeam()).forEach(p -> lines.add(playerLine(p)));
        return String.join("\n", lines);
    }

    private String playerLine(Player p) {
        return book.add(false, "%s (%s) %d/%d/%d, %d damage, %d CS, %d gold, %d vision score, %d%% kill participation"
                .formatted(p.champion(), role(p), p.kills(), p.deaths(), p.assists(), p.damage(), p.cs(), p.gold(),
                        p.vision(), facts.killParticipation(p)), p.champion());
    }

    /** Tool definitions for the Responses API. */
    List<Map<String, Object>> definitions() {
        return List.of(
                tool("compare_lane", "Compare a player with their lane opponent: gold and CS at 10 and 15 minutes, final gold and damage, and how often they killed each other.", true),
                tool("get_deaths", "Every death of a player: when, who killed them, how many helped, and what the enemy took right after.", true),
                tool("get_early_impact", "Kills a player took part in before 15 minutes, by victim. Use it to see whether a jungler or support helped the lanes.", true),
                tool("get_objectives", "Dragons, Barons and Rift Heralds taken by each team, with times.", false));
    }

    private Map<String, Object> tool(String name, String description, boolean perChampion) {
        Map<String, Object> props = perChampion
                ? Map.of("champion", Map.of("type", "string", "enum", champions)) : Map.of();
        return Map.of("type", "function", "name", name, "description", description, "strict", true,
                "parameters", Map.of("type", "object", "properties", props,
                        "required", perChampion ? List.of("champion") : List.of(), "additionalProperties", false));
    }

    /** Run a tool call. Bad names or arguments get an explanation the agent can act on. */
    String run(String name, String champion) {
        if ("get_objectives".equals(name)) return objectives();
        Player p = facts.onTeam(teamId, champion == null ? "" : champion).orElse(null);
        if (p == null) return "No such champion on the accused team. Use one of: " + String.join(", ", champions);
        return switch (name) {
            case "compare_lane" -> compareLane(p);
            case "get_deaths" -> deaths(p);
            case "get_early_impact" -> earlyImpact(p);
            default -> "Unknown tool.";
        };
    }

    private String compareLane(Player p) {
        Player o = facts.laneOpponent(p).orElse(null);
        if (o == null) return "No lane opponent is known for " + p.champion() + ".";
        List<String> lines = new ArrayList<>();
        lines.add(book.add(true, "%s finished with %d damage and %d gold, lane opponent %s with %d damage and %d gold"
                .formatted(p.champion(), p.damage(), p.gold(), o.champion(), o.damage(), o.gold()), p.champion(), o.champion()));
        for (int minute : new int[]{10, 15}) {
            Snapshot mine = facts.snapshot(minute, p).orElse(null);
            Snapshot theirs = facts.snapshot(minute, o).orElse(null);
            if (mine == null || theirs == null) continue;
            int diff = mine.gold() - theirs.gold();
            lines.add(book.add(true, "At %d minutes %s was %d gold %s %s, with %d CS against %d"
                    .formatted(minute, p.champion(), Math.abs(diff), diff < 0 ? "behind" : "ahead of", o.champion(),
                            mine.cs(), theirs.cs()), p.champion(), o.champion()));
        }
        if (facts.hasTimeline()) {
            lines.add(book.add(true, killsBetween(o, p) + "; " + killsBetween(p, o), p.champion(), o.champion()));
        }
        return String.join("\n", lines);
    }

    private String killsBetween(Player killer, Player victim) {
        List<Kill> kills = facts.deathsOf(victim).stream().filter(k -> k.killerId() == killer.id()).toList();
        return "%s killed %s %d times (%d of them solo)".formatted(killer.champion(), victim.champion(), kills.size(),
                kills.stream().filter(k -> k.assistIds().isEmpty()).count());
    }

    private String deaths(Player p) {
        if (!facts.hasTimeline()) return "Death details aren't available for this match.";
        List<Kill> deaths = facts.deathsOf(p);
        if (deaths.isEmpty()) return book.add(true, p.champion() + " never died", p.champion());
        List<String> lines = new ArrayList<>();
        long early = deaths.stream().filter(k -> k.second() < 600).count();
        long late = deaths.stream().filter(k -> k.second() >= 1200).count();
        lines.add(book.add(true, "%s died %d times: %d before 10 minutes, %d between 10 and 20, %d after 20 minutes"
                .formatted(p.champion(), deaths.size(), early, deaths.size() - early - late, late), p.champion()));
        for (Kill k : deaths) {
            String killer = facts.byId(k.killerId()).map(Player::champion).orElse("a tower or minions");
            String text = "%s died at %s to %s, %s".formatted(p.champion(), MatchFacts.clock(k.second()), killer,
                    k.assistIds().isEmpty() ? "with nobody helping" : "with " + k.assistIds().size() + " helping");
            Objective lost = facts.lostAfter(k, teamId).orElse(null);
            if (lost != null) text += "; the enemy took " + lost.name() + " " + (lost.second() - k.second()) + " seconds later";
            lines.add(book.add(true, text, p.champion()));
        }
        return String.join("\n", lines);
    }

    private String earlyImpact(Player p) {
        if (!facts.hasTimeline()) return "Early game details aren't available for this match.";
        Map<String, Integer> victims = new TreeMap<>();
        int count = 0;
        for (Kill k : facts.kills()) {
            if (k.second() >= 900 || (k.killerId() != p.id() && !k.assistIds().contains(p.id()))) continue;
            Player victim = facts.byId(k.victimId()).orElse(null);
            if (victim == null) continue;
            victims.merge(victim.champion() + " (" + role(victim) + ")", 1, Integer::sum);
            count++;
        }
        String text = p.champion() + " took part in " + count + " kills before 15 minutes";
        if (count > 0) text += ": " + victims;
        return book.add(true, text, p.champion());
    }

    private String objectives() {
        if (!facts.hasTimeline()) return "Objective times aren't available for this match.";
        List<String> lines = new ArrayList<>();
        for (Objective o : facts.objectives()) {
            if (o.name().startsWith("a")) continue; // towers and inhibitors: too many to be useful
            lines.add(book.add(true, (o.teamId() == teamId ? "The accused team" : "The enemy") + " took "
                    + o.name() + " at " + MatchFacts.clock(o.second())));
        }
        return lines.isEmpty() ? book.add(true, "Nobody took a dragon, Baron or Rift Herald") : String.join("\n", lines);
    }

    private int enemyTeam() {
        return teamId == 100 ? 200 : 100;
    }

    private static String role(Player p) {
        return switch (p.role()) {
            case "TOP" -> "top";
            case "JUNGLE" -> "jungle";
            case "MIDDLE" -> "mid";
            case "BOTTOM" -> "bot carry";
            case "UTILITY" -> "support";
            default -> "unknown role";
        };
    }
}
