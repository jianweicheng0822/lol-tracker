package com.jw.backend.roast;

import java.util.*;

/**
 * Every fact shown to the agent in one run, each with an id. The agent has to cite these ids, so
 * the server can check that a claim rests on something it was really told.
 */
final class FactBook {

    /**
     * @param champions the champions the fact is about; empty for facts about the match itself
     * @param lookedUp  true if a tool call returned it, false if it was in the opening summary
     */
    record Fact(String id, String text, Set<String> champions, boolean lookedUp) {}

    private final Map<String, Fact> byId = new LinkedHashMap<>();

    /** Facts about the whole team, kept for the closing line so it has something new to say. */
    private final List<String> closing = new ArrayList<>();

    /** Record a fact and return it as "[F3] text". The same text keeps its first id. */
    String add(boolean lookedUp, String text, String... champions) {
        for (Fact f : byId.values()) {
            if (f.text().equals(text)) return "[" + f.id() + "] " + text;
        }
        String id = "F" + (byId.size() + 1);
        byId.put(id, new Fact(id, text, new LinkedHashSet<>(List.of(champions)), lookedUp));
        return "[" + id + "] " + text;
    }

    /** Record a fact for the closing line. It has no id: the player lines can't use it. */
    String addClosing(String text) {
        if (!closing.contains(text)) closing.add(text);
        return "- " + text;
    }

    List<String> closing() {
        return closing;
    }

    Fact get(String id) {
        return byId.get(id);
    }

    /** Texts of the facts about this champion, plus those about the match itself. */
    List<String> textsAbout(String champion) {
        return byId.values().stream()
                .filter(f -> f.champions().isEmpty() || f.champions().contains(champion)).map(Fact::text).toList();
    }

}
