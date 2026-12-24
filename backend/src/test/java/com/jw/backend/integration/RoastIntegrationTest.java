package com.jw.backend.integration;

import com.jw.backend.entity.AppUser;
import com.jw.backend.repository.AppUserRepository;
import com.jw.backend.region.RiotRegion;
import com.jw.backend.roast.MatchRoastRepository;
import com.jw.backend.roast.ResponsesClient;
import com.jw.backend.security.JwtUtil;
import com.jw.backend.service.RiotApiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Asking for a verdict, stored in a real PostgreSQL. Riot and OpenAI are faked. */
class RoastIntegrationTest extends BaseIntegrationSupport {

    @MockitoBean private RiotApiService riot;
    @MockitoBean private ResponsesClient openAi;
    @Autowired private MatchRoastRepository repository;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private AppUserRepository users;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        if (users.findByUsername("roast-sam").isEmpty()) users.save(new AppUser("roast-sam", "no-login", true));
        String[] roles = {"TOP", "JUNGLE", "MIDDLE", "BOTTOM", "UTILITY"};
        List<Map<String, Object>> players = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            players.add(Map.of("participantId", i + 1, "puuid", "p" + i, "championName", "Champ" + i, "teamPosition", roles[i % 5],
                    "teamId", i < 5 ? 100 : 200, "kills", 2, "deaths", 5 + i % 5, "win", i >= 5));
        }
        when(riot.getMatchDetail("NA1_9", RiotRegion.NA)).thenReturn(objectMapper.writeValueAsString(
                Map.of("info", Map.of("queueId", 420, "gameDuration", 1800, "participants", players))));
        when(openAi.create(any())).thenThrow(new IllegalStateException("OpenAI is down"));
    }

    @Test
    void guestsAreTurnedAwayBeforeAnythingIsSpent() throws Exception {
        mockMvc.perform(post("/api/roast").param("matchId", "NA1_9").param("region", "NA"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(openAi);
        assertEquals(0, repository.count());
    }

    @Test
    void openAiDown_stillAnswersAndRemembersIt() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/roast").header("Authorization", "Bearer " + jwtUtil.generateToken("roast-sam")).param("matchId", "NA1_9").param("region", "NA"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.source").value("rules"))
                    .andExpect(jsonPath("$.teamId").value(100));
        }
        verify(openAi, times(1)).create(any());
        assertEquals(1, repository.count());
        assertTrue(repository.findByMatchIdAndTeamId("NA1_9", 100).isPresent());
    }
}
