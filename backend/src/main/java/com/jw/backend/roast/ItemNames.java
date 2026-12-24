package com.jw.backend.roast;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Item names and prices from Riot's public Data Dragon files, so jokes can be about builds. */
@Component
public class ItemNames {

    private static final Logger log = LoggerFactory.getLogger(ItemNames.class);
    /** Finished items cost at least this much; cheaper ones are boots, starters and components. */
    private static final int BIG_ITEM_GOLD = 2_000;

    /** @param big a finished item, not a component */
    public record Item(String en, String zh, boolean big) {
        boolean starter() { return en.startsWith("Doran's"); }

        @Override
        public String toString() { return en + " (" + zh + ")"; }
    }

    private final ObjectMapper objectMapper;
    private final RestClient client;
    private final Map<String, Map<Integer, Item>> byPatch = new ConcurrentHashMap<>();

    public ItemNames(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        JdkClientHttpRequestFactory http = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        http.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(http).baseUrl("https://ddragon.leagueoflegends.com/cdn/").build();
    }

    /**
     * The items of the patch a game was played on.
     *
     * @param gameVersion Riot's version, e.g. "16.24.846.9498"
     * @return item id to item; empty when it can't be loaded, and then there are just no item jokes
     */
    public Map<Integer, Item> forVersion(String gameVersion) {
        if (!gameVersion.matches("\\d+\\.\\d+\\..*")) return Map.of();
        String[] parts = gameVersion.split("\\.");
        String patch = parts[0] + "." + parts[1] + ".1";
        Map<Integer, Item> known = byPatch.get(patch);
        if (known != null) return known;
        try {
            Map<Integer, Item> items = parse(load(patch, "en_US"), load(patch, "zh_CN"));
            byPatch.put(patch, items);
            return items;
        } catch (RuntimeException e) {
            log.warn("Item names for {} not loaded: {}", patch, e.getMessage());
            return Map.of();
        }
    }

    private JsonNode load(String patch, String language) {
        return objectMapper.readTree(client.get().uri(patch + "/data/" + language + "/item.json").retrieve().body(byte[].class));
    }

    static Map<Integer, Item> parse(JsonNode english, JsonNode chinese) {
        Map<Integer, Item> items = new HashMap<>();
        for (Map.Entry<String, JsonNode> e : english.path("data").properties()) {
            JsonNode item = e.getValue();
            boolean big = item.path("gold").path("total").asInt(0) >= BIG_ITEM_GOLD && item.path("into").isEmpty();
            String en = item.path("name").asText("");
            items.put(Integer.parseInt(e.getKey()), new Item(en, chinese.path("data").path(e.getKey()).path("name").asText(en), big));
        }
        return Map.copyOf(items);
    }
}
