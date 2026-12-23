package com.jw.backend.roast;

import jakarta.persistence.*;
import java.time.Instant;

/** The stored verdict for one team of one match (see V14 migration). */
@Entity
@Table(name = "match_roasts")
public class MatchRoast {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 40)
    private String matchId;

    @Column(name = "team_id", nullable = false)
    private int teamId;

    /** "ai", or "rules" when the agent failed and the rule-based verdict was used. */
    @Column(nullable = false, length = 10)
    private String source;

    /** The {@link RoastDto} as JSON. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "input_tokens", nullable = false)
    private int inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private int outputTokens;

    @Column(name = "created_at", nullable = false, columnDefinition = "TIMESTAMPTZ")
    private Instant createdAt = Instant.now();

    public MatchRoast() {
    }

    public MatchRoast(String matchId, int teamId) {
        this.matchId = matchId;
        this.teamId = teamId;
    }

    void update(String source, String content, int inputTokens, int outputTokens) {
        this.source = source;
        this.content = content;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getMatchId() { return matchId; }
    public int getTeamId() { return teamId; }
    public String getSource() { return source; }
    public String getContent() { return content; }
    public int getInputTokens() { return inputTokens; }
    public int getOutputTokens() { return outputTokens; }
    public Instant getCreatedAt() { return createdAt; }
}
