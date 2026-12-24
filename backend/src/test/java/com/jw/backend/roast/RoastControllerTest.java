package com.jw.backend.roast;

import com.jw.backend.entity.AppUser;
import com.jw.backend.region.RiotRegion;
import com.jw.backend.repository.AppUserRepository;
import com.jw.backend.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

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
    @MockitoBean private AppUserRepository users;

    @BeforeEach
    void samHasAnAccount() {
        AppUser sam = new AppUser("sam", "hash", true);
        ReflectionTestUtils.setField(sam, "id", 7L);
        when(users.findByUsername("sam")).thenReturn(Optional.of(sam));
    }

    @Test
    void returnsTheVerdict() throws Exception {
        RoastDto roast = new RuleVerdict(RoastTestData.facts(), 100).toDto();
        when(roastService.roast("NA1_1", RiotRegion.NA, "p3", "user-7")).thenReturn(roast);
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
        // A login token of an account that was renamed or deleted
        mockMvc.perform(post("/api/roast").principal(() -> "old-name").param("matchId", "NA1_1").param("region", "NA"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(roastService);
    }

    @Test
    void refusesBadInput() throws Exception {
        // Other spellings of NA1_1 would be stored, and paid for, as another match
        for (String matchId : List.of("../secrets", "na1_1", "NA1_01", "NA1_1 ", "NA1_")) {
            mockMvc.perform(post("/api/roast").principal(() -> "sam").param("matchId", matchId).param("region", "NA"))
                    .andExpect(status().isBadRequest());
        }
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
