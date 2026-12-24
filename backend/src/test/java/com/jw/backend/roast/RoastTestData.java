package com.jw.backend.roast;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One made-up match for the roast tests: team 100 lost and Ahri was far behind Katarina. */
final class RoastTestData {

    static final ObjectMapper MAPPER = new ObjectMapper();
    static final String MATCH_ID = "NA1_1";

    private RoastTestData() {}

    static String detailJson(int queueId, int durationSec) {
        return MAPPER.writeValueAsString(Map.of("info", Map.of("queueId", queueId, "gameDuration", durationSec, "gameVersion", "16.24.1.1",
                "teams", List.of(team(100, 0, 2), team(200, 8, 2)), "participants", List.of(
                player(1, "Shen", "TOP", 1, 5, 8, 10200, 8500), player(2, "Graves", "JUNGLE", 7, 6, 5, 18700, 12000),
                player(3, "Ahri", "MIDDLE", 2, 9, 1, 10484, 9000), player(4, "Draven", "BOTTOM", 5, 8, 1, 15400, 11000),
                player(5, "Alistar", "UTILITY", 1, 11, 10, 4900, 6800),
                player(6, "Garen", "TOP", 5, 1, 3, 20500, 13100), player(7, "Zac", "JUNGLE", 3, 2, 16, 12100, 11000),
                player(8, "Katarina", "MIDDLE", 14, 3, 8, 31324, 14900), player(9, "Vayne", "BOTTOM", 11, 5, 9, 24100, 13900),
                player(10, "Leona", "UTILITY", 6, 5, 17, 13900, 9400)))));
    }

    private static Map<String, Object> team(int id, int towers, int dragons) {
        return Map.of("teamId", id, "objectives", Map.of("tower", Map.of("kills", towers), "dragon", Map.of("kills", dragons)));
    }

    private static Map<String, Object> player(int id, String champion, String role, int k, int d, int a, int damage, int gold) {
        return Map.ofEntries(Map.entry("participantId", id), Map.entry("puuid", "p" + id), Map.entry("championName", champion),
                Map.entry("riotIdGameName", "SecretName" + id), Map.entry("teamPosition", role),
                Map.entry("teamId", id <= 5 ? 100 : 200), Map.entry("kills", k), Map.entry("deaths", d),
                Map.entry("assists", a), Map.entry("goldEarned", gold), Map.entry("totalDamageDealtToChampions", damage),
                Map.entry("totalMinionsKilled", 150), Map.entry("neutralMinionsKilled", 10),
                Map.entry("visionScore", 20), Map.entry("totalTimeSpentDead", 264),
                Map.entry("item0", 1056), Map.entry("item1", id == 3 ? 0 : 3157), Map.entry("item2", 3157), Map.entry("item3", 1028),
                Map.entry("visionWardsBoughtInGame", id == 3 ? 0 : 2), Map.entry("tripleKills", id == 8 ? 2 : 0),
                Map.entry("quadraKills", id == 8 ? 1 : 0), Map.entry("objectivesStolen", id == 7 ? 1 : 0), Map.entry("win", id > 5));
    }

    /**
     * Katarina kills Ahri alone at 5:12 and with help at 16:00; a dragon follows 30 seconds after that.
     * Alistar dies to Vayne and Leona at 7:20 and to a tower at 8:00.
     */
    static String timelineJson() {
        List<Map<String, Object>> frames = new ArrayList<>();
        for (int minute = 0; minute <= 20; minute++) {
            Map<String, Object> players = new HashMap<>();
            for (int id = 1; id <= 10; id++) {
                players.put(String.valueOf(id), Map.of("totalGold", minute * (id == 8 ? 500 : 300),
                        "minionsKilled", minute * 6, "jungleMinionsKilled", 0));
            }
            List<Map<String, Object>> events = switch (minute) {
                case 6 -> List.of(Map.of("type", "CHAMPION_KILL", "timestamp", 312_000, "killerId", 8, "victimId", 3));
                case 8 -> List.of(
                        Map.of("type", "CHAMPION_KILL", "timestamp", 440_000, "killerId", 9, "victimId", 5,
                                "assistingParticipantIds", List.of(10), "position", Map.of("x", 12209, "y", 4623)),
                        Map.of("type", "CHAMPION_KILL", "timestamp", 480_000, "killerId", 0, "victimId", 5,
                                "position", Map.of("x", 13000, "y", 10000)));
                case 17 -> List.of(
                        Map.of("type", "CHAMPION_KILL", "timestamp", 960_000, "killerId", 8, "victimId", 3,
                                "assistingParticipantIds", List.of(7)),
                        Map.of("type", "ELITE_MONSTER_KILL", "timestamp", 990_000, "monsterType", "DRAGON", "killerTeamId", 200),
                        Map.of("type", "BUILDING_KILL", "timestamp", 1_015_000, "buildingType", "TOWER_BUILDING", "teamId", 100));
                default -> List.of();
            };
            frames.add(Map.of("timestamp", minute * 60_000 + 20, "participantFrames", players, "events", events));
        }
        return MAPPER.writeValueAsString(Map.of("info", Map.of("frames", frames)));
    }

    static final Map<Integer, ItemNames.Item> ITEMS = Map.of(1056, new ItemNames.Item("Doran's Ring", "多兰之戒", false),
            3157, new ItemNames.Item("Zhonya's Hourglass", "中娅沙漏", true), 1028, new ItemNames.Item("Ruby Crystal", "红水晶", false));

    /** Item names without the network. */
    static ItemNames itemNames() {
        return new ItemNames(MAPPER) {
            @Override
            public Map<Integer, Item> forVersion(String gameVersion) {
                return ITEMS;
            }
        };
    }

    static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    static MatchFacts facts() {
        return new MatchFacts(MATCH_ID, json(detailJson(420, 1560)), json(timelineJson()));
    }
}
