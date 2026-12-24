package com.jw.backend.roast;

import com.jw.backend.exception.RateLimitException;
import com.jw.backend.region.RiotRegion;
import com.jw.backend.service.RateLimitService;
import com.jw.backend.service.RiotApiService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gets the "who threw?" verdict for a team: the stored one if there is one, otherwise a new one
 * from the AI agent, otherwise one from the rules. The button always works; only the AI is limited.
 */
@Service
public class RoastService {

    private static final Logger log = LoggerFactory.getLogger(RoastService.class);

    /** After the agent fails on a match, use the rules this long before paying for another try. */
    static final Duration RETRY_AI_AFTER = Duration.ofHours(24);

    private final RiotApiService riotApiService;
    private final RoastAgent agent;
    private final MatchRoastRepository repository;
    private final RateLimitService rateLimitService;
    private final ObjectMapper objectMapper;
    /** A verdict takes up to 90 seconds, so one user can't hold many of the server's threads. */
    private static final int MAX_AT_ONCE = 3;
    private final ConcurrentHashMap<String, Integer> running = new ConcurrentHashMap<>();
    /** Verdicts being made right now, so two people opening the same match pay for one. */
    private final ConcurrentHashMap<String, CompletableFuture<RoastDto>> inProgress = new ConcurrentHashMap<>();

    public RoastService(RiotApiService riotApiService, RoastAgent agent, MatchRoastRepository repository,
                        RateLimitService rateLimitService, ObjectMapper objectMapper) {
        this.riotApiService = riotApiService;
        this.agent = agent;
        this.repository = repository;
        this.rateLimitService = rateLimitService;
        this.objectMapper = objectMapper;
    }

    /**
     * @param puuid    whose team to judge; the losing team when null or not in the match
     * @param user     used to limit how many new AI verdicts one user can cause
     */
    public RoastDto roast(String matchId, RiotRegion region, String puuid, String user) {
        if (running.merge(user, 1, Integer::sum) > MAX_AT_ONCE) {
            release(user);
            throw new RateLimitException("Wait for your other matches to be judged first.");
        }
        try {
            return judge(matchId, region, puuid, user);
        } finally {
            release(user);
        }
    }

    private void release(String user) {
        running.computeIfPresent(user, (u, n) -> n > 1 ? n - 1 : null);
    }

    private RoastDto judge(String matchId, RiotRegion region, String puuid, String user) {
        JsonNode detail = objectMapper.readTree(riotApiService.getMatchDetail(matchId, region));
        MatchFacts facts = new MatchFacts(matchId, detail, null);
        String unsupported = facts.unsupportedReason();
        if (unsupported != null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, unsupported);
        int teamId = Optional.ofNullable(puuid).flatMap(facts::byPuuid)
                .or(() -> facts.players().stream().filter(p -> !p.win()).findFirst())
                .map(MatchFacts.Player::teamId).orElse(100);

        String key = matchId + ":" + teamId;
        CompletableFuture<RoastDto> mine = new CompletableFuture<>();
        CompletableFuture<RoastDto> existing = inProgress.putIfAbsent(key, mine);
        if (existing != null) {
            try {
                return existing.join();
            } catch (CompletionException e) {
                return new RuleVerdict(facts, teamId).toDto();
            }
        }
        try {
            RoastDto roast = storedOrNew(facts, detail, region, teamId, user);
            mine.complete(roast);
            return roast;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inProgress.remove(key);
        }
    }

    private RoastDto storedOrNew(MatchFacts facts, JsonNode detail, RiotRegion region, int teamId, String user) {
        MatchRoast stored = repository.findByMatchIdAndTeamId(facts.matchId(), teamId).orElse(null);
        if (stored != null && ("ai".equals(stored.getSource())
                || stored.getCreatedAt().isAfter(Instant.now().minus(RETRY_AI_AFTER)))) {
            return objectMapper.readValue(stored.getContent(), RoastDto.class);
        }
        if (!rateLimitService.tryReserveRoast(user)) {
            return new RuleVerdict(facts, teamId).toDto(); // not stored: the AI may get to it later
        }

        String timelineJson = riotApiService.tryGetMatchTimeline(facts.matchId(), region);
        MatchFacts full = timelineJson == null ? facts
                : new MatchFacts(facts.matchId(), detail, objectMapper.readTree(timelineJson));
        long start = System.currentTimeMillis();
        RoastAgent.Result result = agent.investigate(full, teamId);
        RoastDto roast = result.roast() != null ? result.roast() : new RuleVerdict(full, teamId).toDto();
        log.info("Roast for {} team {}: {} in {} ms, lookups {}, {} input + {} output tokens", facts.matchId(), teamId,
                roast.source(), System.currentTimeMillis() - start, roast.steps(), result.inputTokens(), result.outputTokens());

        MatchRoast row = stored != null ? stored : new MatchRoast(facts.matchId(), teamId);
        row.update(roast.source(), objectMapper.writeValueAsString(roast), result.inputTokens(), result.outputTokens());
        try {
            repository.save(row);
        } catch (DataIntegrityViolationException e) {
            log.info("Another server stored the roast for {} first", facts.matchId());
        }
        return roast;
    }
}
