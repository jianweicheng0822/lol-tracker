package com.jw.backend.roast;

import com.jw.backend.region.RiotRegion;
import com.jw.backend.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(RoastController.class)
@AutoConfigureMockMvc(addFilters = false)
class RoastControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private JwtUtil jwtUtil;
    @MockitoBean private RoastService roastService;

    @Test
    void returnsTheVerdict() throws Exception {
        RoastDto roast = new RuleVerdict(RoastTestData.facts(), 100).toDto();
        when(roastService.roast("NA1_1", RiotRegion.NA, "p3", "sam")).thenReturn(roast);
        mockMvc.perform(post("/api/roast").principal(() -> "sam").param("matchId", "NA1_1").param("region", "NA").param("puuid", "p3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("rules"))
                .andExpect(jsonPath("$.worst.champion").value("Ahri"))
                .andExpect(jsonPath("$.worst.line.zh").isNotEmpty());
    }

    @Test
    void needsALogin() throws Exception {
        mockMvc.perform(post("/api/roast").param("matchId", "NA1_1").param("region", "NA"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(roastService);
    }

    @Test
    void refusesBadInput() throws Exception {
        mockMvc.perform(post("/api/roast").principal(() -> "sam").param("matchId", "../secrets").param("region", "NA"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(roastService);
    }

    @Test
    void passesOnWhyAMatchCannotBeJudged() throws Exception {
        when(roastService.roast(any(), any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This game was too short to judge."));
        mockMvc.perform(post("/api/roast").principal(() -> "sam").param("matchId", "NA1_1").param("region", "NA"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.message").value("This game was too short to judge."));
    }
}
