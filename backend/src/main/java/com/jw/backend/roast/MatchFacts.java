package com.jw.backend.roast;

import tools.jackson.databind.JsonNode;

import java.util.*;

/**
 * What we know about a finished 5v5 match, read from Riot's match detail and (when we could get
 * it) the match timeline. Players are identified by champion; no Riot IDs leave this class.
 */
public final class MatchFacts {

    /** Queues with lanes and a fixed 5v5: normals, ranked, Clash. Not ARAM, Arena or custom games. */
    static final Set<Integer> SUPPORTED_QUEUES = Set.of(400, 420, 430, 440, 480, 490, 700);
    /** Shorter games are remakes or early surrenders with nothing to judge. */
    static final int MIN_DURATION_SEC = 600;
    /** An objective lost this soon after a death counts as following from it. */
    static final int FOLLOW_UP_SEC = 60;

    public record Player(int id, String puuid, String champion, String role, int teamId, int kills, int deaths,
                         int assists, int damage, int cs, int gold, int vision, int secondsDead, Extras extras, boolean win) {
        boolean isSupport() { return "UTILITY".equals(role); }
    }

    /**
     * @param items the item ids in the 6 slots at the end; empty slots are left out
     * @param stolen dragons, Barons and Heralds taken from under the other team
     */
    public record Extras(List<Integer> items, int controlWards, int triples, int quadras, int pentas, int stolen) {}

    /** @param x,y where the victim fell, in Riot's map units: (0, 0) is the blue base corner */
    public record Kill(int second, int killerId, int victimId, List<Integer> assistIds, int x, int y) {}

    /** @param teamId the team that took it */
    public record Objective(int second, String name, int teamId) {}

    /** A player's gold and CS at a minute mark. */
    public record Snapshot(int gold, int cs) {}

    private final String matchId;
    private final int queueId;
    private final int durationSec;
    private final String gameVersion;
    private final List<Player> players = new ArrayList<>();
    private final List<Kill> kills = new ArrayList<>();
    private final List<Objective> objectives = new ArrayList<>();
    /** minute -> participant id -> snapshot */
    private final Map<Integer, Map<Integer, Snapshot>> snapshots = new HashMap<>();
    /** minute -> how much more gold team 100 had than team 200 */
    private final NavigableMap<Integer, Integer> goldLead = new TreeMap<>();
    /** team id -> objective ("tower", "dragon", "baron") -> how many they took */
    private final Map<Integer, Map<String, Integer>> taken = new HashMap<>();
    private final boolean hasTimeline;

    /** @param timeline Match-v5 timeline, or null when it isn't available */
    public MatchFacts(String matchId, JsonNode detail, JsonNode timeline) {
        this.matchId = matchId;
        JsonNode info = detail.path("info");
        this.queueId = info.path("queueId").asInt(0);
        this.durationSec = info.path("gameDuration").asInt(0);
        this.gameVersion = info.path("gameVersion").asText("");
        int index = 0;
        for (JsonNode p : info.path("participants")) {
            index++;
            players.add(new Player(p.path("participantId").asInt(index), p.path("puuid").asText(""),
                    p.path("championName").asText("Unknown"), p.path("teamPosition").asText(""),
                    p.path("teamId").asInt(0), p.path("kills").asInt(0), p.path("deaths").asInt(0),
                    p.path("assists").asInt(0), p.path("totalDamageDealtToChampions").asInt(0),
                    p.path("totalMinionsKilled").asInt(0) + p.path("neutralMinionsKilled").asInt(0),
                    p.path("goldEarned").asInt(0), p.path("visionScore").asInt(0),
                    p.path("totalTimeSpentDead").asInt(0), extras(p), p.path("win").asBoolean(false)));
        }
        for (JsonNode t : info.path("teams")) {
            Map<String, Integer> counts = new HashMap<>();
            for (String name : List.of("tower", "dragon", "baron")) {
                counts.put(name, t.path("objectives").path(name).path("kills").asInt(0));
            }
            taken.put(t.path("teamId").asInt(0), counts);
        }
        this.hasTimeline = timeline != null && timeline.path("info").path("frames").size() > 0;
        if (hasTimeline) readTimeline(timeline.path("info").path("frames"));
    }

    private static Extras extras(JsonNode p) {
        List<Integer> items = new ArrayList<>();
        for (int slot = 0; slot < 6; slot++) {
            int id = p.path("item" + slot).asInt(0);
            if (id != 0) items.add(id);
        }
        // Riot counts every triple inside a quadra too, so only the best one is worth telling
        int pentas = p.path("pentaKills").asInt(0);
        int quadras = pentas > 0 ? 0 : p.path("quadraKills").asInt(0);
        int triples = pentas + quadras > 0 ? 0 : p.path("tripleKills").asInt(0);
        return new Extras(items, p.path("visionWardsBoughtInGame").asInt(0), triples, quadras, pentas, p.path("objectivesStolen").asInt(0));
    }

    private void readTimeline(JsonNode frames) {
        for (JsonNode frame : frames) {
            int minute = Math.round(frame.path("timestamp").asInt(0) / 60_000f);
            int lead = 0;
            for (Player p : players) {
                int gold = frame.path("participantFrames").path(String.valueOf(p.id())).path("totalGold").asInt(0);
                lead += p.teamId() == 100 ? gold : -gold;
            }
            goldLead.put(minute, lead);
            if (minute == 10 || minute == 15) {
                Map<Integer, Snapshot> at = new HashMap<>();
                for (Player p : players) {
                    JsonNode f = frame.path("participantFrames").path(String.valueOf(p.id()));
                    at.put(p.id(), new Snapshot(f.path("totalGold").asInt(0),
                            f.path("minionsKilled").asInt(0) + f.path("jungleMinionsKilled").asInt(0)));
                }
                snapshots.putIfAbsent(minute, at);
            }
            for (JsonNode e : frame.path("events")) {
                int second = e.path("timestamp").asInt(0) / 1000;
                switch (e.path("type").asText("")) {
                    case "CHAMPION_KILL" -> {
                        List<Integer> assists = new ArrayList<>();
                        for (JsonNode a : e.path("assistingParticipantIds")) assists.add(a.asInt());
                        kills.add(new Kill(second, e.path("killerId").asInt(0), e.path("victimId").asInt(0), assists,
                                e.path("position").path("x").asInt(0), e.path("position").path("y").asInt(0)));
                    }
                    case "ELITE_MONSTER_KILL" -> {
                        String name = switch (e.path("monsterType").asText("")) {
                            case "DRAGON" -> "dragon";
                            case "BARON_NASHOR" -> "Baron";
                            case "RIFTHERALD" -> "Rift Herald";
                            default -> null;
                        };
                        if (name != null) objectives.add(new Objective(second, name, e.path("killerTeamId").asInt(0)));
                    }
                    case "BUILDING_KILL" -> {
                        // teamId is the side that lost the building
                        int taker = e.path("teamId").asInt(0) == 100 ? 200 : 100;
                        objectives.add(new Objective(second,
                                "TOWER_BUILDING".equals(e.path("buildingType").asText("")) ? "a tower" : "an inhibitor", taker));
                    }
                    default -> { }
                }
            }
        }
    }

    public String matchId() { return matchId; }
    public int durationSec() { return durationSec; }
    public String gameVersion() { return gameVersion; }
    public int durationMin() { return durationSec / 60; }
    public List<Player> players() { return players; }
    public List<Kill> kills() { return kills; }
    public List<Objective> objectives() { return objectives; }
    public boolean hasTimeline() { return hasTimeline; }

    /** Why this match can't be judged, or null if it can. */
    public String unsupportedReason() {
        if (!SUPPORTED_QUEUES.contains(queueId)) return "Only normal and ranked Summoner's Rift games can be judged.";
        if (durationSec < MIN_DURATION_SEC) return "This game was too short to judge.";
        if (team(100).size() != 5 || team(200).size() != 5) return "This game doesn't have two full teams.";
        return null;
    }

    public List<Player> team(int teamId) {
        return players.stream().filter(p -> p.teamId() == teamId).toList();
    }

    public Optional<Player> byPuuid(String puuid) {
        return players.stream().filter(p -> !p.puuid().isEmpty() && p.puuid().equals(puuid)).findFirst();
    }

    public Optional<Player> byId(int id) {
        return players.stream().filter(p -> p.id() == id).findFirst();
    }

    public Optional<Player> onTeam(int teamId, String champion) {
        return team(teamId).stream().filter(p -> p.champion().equals(champion)).findFirst();
    }

    /** The enemy in the same role, if Riot reported roles for both. */
    public Optional<Player> laneOpponent(Player p) {
        if (p.role().isEmpty()) return Optional.empty();
        return players.stream().filter(o -> o.teamId() != p.teamId() && o.role().equals(p.role())).findFirst();
    }

    public int teamKills(int teamId) {
        return team(teamId).stream().mapToInt(Player::kills).sum();
    }

    /** Percent of the team's kills this player had a kill or assist in. */
    public int killParticipation(Player p) {
        int total = teamKills(p.teamId());
        return total == 0 ? 0 : Math.min(100, Math.round(100f * (p.kills() + p.assists()) / total));
    }

    public Optional<Snapshot> snapshot(int minute, Player p) {
        return Optional.ofNullable(snapshots.getOrDefault(minute, Map.of()).get(p.id()));
    }

    public List<Kill> deathsOf(Player p) {
        return kills.stream().filter(k -> k.victimId() == p.id()).toList();
    }

    /** The first objective the enemy took within a minute of this death. */
    public Optional<Objective> lostAfter(Kill death, int teamId) {
        return objectives.stream().filter(o -> o.teamId() != teamId && o.second() >= death.second()
                && o.second() - death.second() <= FOLLOW_UP_SEC).findFirst();
    }

    /** The enemy who killed this player most; empty without a timeline or if no enemy champion did. */
    public Optional<Player> topKiller(Player p) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        deathsOf(p).forEach(k -> counts.merge(k.killerId(), 1, Integer::sum));
        return counts.entrySet().stream().max(Map.Entry.comparingByValue())
                .flatMap(e -> byId(e.getKey()));
    }

    /** How many of "tower", "dragon" or "baron" the team took; empty if Riot didn't say. */
    public Optional<Integer> taken(int teamId, String objective) {
        return Optional.ofNullable(taken.get(teamId)).map(counts -> counts.get(objective));
    }

    /** minute -> how much more gold the team had than the enemy; empty without a timeline. */
    public NavigableMap<Integer, Integer> goldLead(int teamId) {
        NavigableMap<Integer, Integer> lead = new TreeMap<>();
        goldLead.forEach((minute, gold) -> lead.put(minute, teamId == 100 ? gold : -gold));
        return lead;
    }

    /** Which part of Summoner's Rift this is, as seen by the team. Good enough for a joke, not exact. */
    static String place(int x, int y, int teamId) {
        final int size = 14_850;
        boolean blue = teamId == 100;
        if (Math.hypot(x, y) < 5_000) return blue ? "in their own base" : "in the enemy base";
        if (Math.hypot(size - x, size - y) < 5_000) return blue ? "in the enemy base" : "in their own base";
        if (y < 2_700 || x > size - 2_700) return "in bot lane";
        if (x < 2_700 || y > size - 2_700) return "in top lane";
        if (Math.abs(x - y) < 1_300) return "in mid lane";
        if (Math.abs(x + y - size) < 1_700) return "in the river";
        return (x + y < size) == blue ? "in their own jungle" : "in the enemy jungle";
    }

    static String clock(int second) {
        return second / 60 + ":" + String.format("%02d", second % 60);
    }
}
