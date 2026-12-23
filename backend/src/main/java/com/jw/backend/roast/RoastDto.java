package com.jw.backend.roast;

import java.util.List;

/**
 * A verdict on one team: who dragged it down, who fed, who tried. Champions only, never Riot IDs.
 * Lines contain champion placeholders like "{MonkeyKing}" that the page swaps for the champion's
 * name in the viewer's language.
 *
 * @param source "ai" or "rules"
 * @param feeder null when nobody else died enough to deserve it
 * @param steps  what the agent looked up, e.g. "compare_lane:Ahri", in order; empty for rules
 */
public record RoastDto(String matchId, int teamId, boolean win, String source,
                       Pick worst, Pick feeder, Pick tried, Line outro, List<String> steps) {

    /**
     * @param compare the stat that looks worst next to the lane opponent; only set for the worst player
     * @param killer  the enemy champion who killed them most; only set for the feeder
     */
    public record Pick(String champion, int kills, int deaths, int assists, int killParticipation,
                       Line line, Compare compare, String killer) {}

    public record Line(String en, String zh) {}

    /** @param stat "damage", "gold" or "deaths" */
    public record Compare(String stat, String opponent, int mine, int theirs) {}
}
