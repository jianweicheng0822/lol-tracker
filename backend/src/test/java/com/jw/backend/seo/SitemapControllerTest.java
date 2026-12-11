package com.jw.backend.seo;

import com.jw.backend.region.RiotRegion;
import com.jw.backend.service.LeaderboardPrefetchService;
import com.jw.backend.service.LeaderboardPrefetchService.ResolvedEntry;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SitemapControllerTest {

    private static ResolvedEntry entry(String riotId) {
        return new ResolvedEntry(riotId, "puuid", "CHALLENGER", "I", 1000, 10, 5, 66.7, 1);
    }

    @Test
    void listsMainPagesAndResolvedTopPlayers() {
        LeaderboardPrefetchService prefetch = mock(LeaderboardPrefetchService.class);
        when(prefetch.getCached(anyString(), anyString(), any())).thenReturn(Optional.empty());
        when(prefetch.getCached(eq("challenger"), eq("RANKED_SOLO_5x5"), eq(RiotRegion.KR)))
                .thenReturn(Optional.of(List.of(entry("Hide on bush#KR1"), entry("Unknown"), entry("A&B#x"))));

        ResponseEntity<String> res = new SitemapController(prefetch).sitemap();

        assertThat(res.getHeaders().getContentType().toString()).startsWith("application/xml");
        String xml = res.getBody();
        assertThat(xml).startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        assertThat(xml).contains("<loc>https://loltracker.lol/</loc>");
        assertThat(xml).contains("<loc>https://loltracker.lol/leaderboard</loc>");
        assertThat(xml).contains("<loc>https://loltracker.lol/player/KR/Hide%20on%20bush/KR1</loc>");
        // "&" stays legal XML
        assertThat(xml).contains("<loc>https://loltracker.lol/player/KR/A&amp;B/x</loc>");
        // No Riot ID yet: left out
        assertThat(xml).doesNotContain("Unknown");
    }

    @Test
    void playerPath_needsNameAndTag() {
        assertThat(SitemapController.playerPath(RiotRegion.NA, "Name # Tag")).isEqualTo("/player/NA/Name/Tag");
        assertThat(SitemapController.playerPath(RiotRegion.NA, "#Tag")).isNull();
        assertThat(SitemapController.playerPath(RiotRegion.NA, "Name#")).isNull();
        assertThat(SitemapController.playerPath(RiotRegion.NA, null)).isNull();
    }
}
