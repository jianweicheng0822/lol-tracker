package com.jw.backend.roast;

import java.util.List;

/**
 * A verdict on one team: who dragged it down, who fed, who tried. Champions only, never Riot IDs.
 * Lines contain champion placeholders like "{MonkeyKing}" that the page swaps for the champion's
 * name in the viewer's language.
 *
 * @param source "ai" or "rules"
 * @param feeder null when nobody else died enough to deserve it
 * @param evidence the number the outro is about; null in verdicts stored before it was included
 * @param steps  what the agent looked up, e.g. "compare_lane:Ahri", in order; empty for rules
 */
public record RoastDto(String matchId, int teamId, boolean win, String source,
                       Pick worst, Pick feeder, Pick tried, Line outro, Evidence evidence, List<String> steps) {

    /**
     * @param charge what the closing case report says about them; null when nobody wrote one
     * @param compare the stat that looks worst next to the lane opponent; only set for the worst player
     * @param deathLog every death in order; only filled for the feeder, and empty without a timeline
     */
    public record Pick(String champion, int kills, int deaths, int assists, int killParticipation,
                       Line line, Line charge, Compare compare, List<Death> deathLog) {
        public Pick {
            if (deathLog == null) deathLog = List.of(); // verdicts stored before deaths were included
        }
    }

    /**
     * @param killer  null when a tower, minions or monsters did it
     * @param helpers enemy champions who assisted; empty means it was a solo kill
     * @param x,y     where it happened, in Riot's map units: (0, 0) is the blue base corner
     */
    public record Death(int second, String killer, List<String> helpers, int x, int y) {}

    public record Line(String en, String zh) {}

    /** @param value e.g. "38:29" (this team first) or "14" */
    public record Evidence(Line label, String value) {}

    /** @param stat "damage", "gold" or "deaths" */
    public record Compare(String stat, String opponent, int mine, int theirs) {}
}
