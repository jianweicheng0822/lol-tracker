/**
 * @file SpaForwardingControllerTest.java
 * @description Unit tests for the controller that serves index.html for app routes.
 * @module backend.test
 */
package com.jw.backend;

import com.jw.backend.security.JwtUtil;
import com.jw.backend.seo.IndexHtml;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Validate that {@link SpaForwardingController} answers app routes with index.html carrying the
 * page's own meta tags, and leaves API paths alone.
 */
@WebMvcTest(SpaForwardingController.class)
@Import(IndexHtml.class)
@AutoConfigureMockMvc(addFilters = false)
class SpaForwardingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtUtil jwtUtil;

    @Test
    void home_isIndexableWithCanonical() throws Exception {
        mockMvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("text/html"))
            .andExpect(header().string("Cache-Control", "no-cache"))
            .andExpect(content().string(containsString("<link rel=\"canonical\" href=\"https://loltracker.lol/\" />")));
    }

    @Test
    void playerPage_hasItsOwnTitleAndCanonical() throws Exception {
        mockMvc.perform(get(URI.create("/player/na/Hide%20on%20bush/KR1")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString(
                    "<title>Hide on bush#KR1: LoL Stats &amp; Match History · LoL Tracker</title>")))
            .andExpect(content().string(containsString(
                    "<link rel=\"canonical\" href=\"https://loltracker.lol/player/NA/Hide%20on%20bush/KR1\" />")));
    }

    @Test
    void playerPage_escapesTheName() throws Exception {
        mockMvc.perform(get(URI.create("/player/NA/%3Cscript%3E/x%22y")))
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString("<script>"))))
            .andExpect(content().string(containsString("&lt;script&gt;#x&quot;y")));
    }

    @Test
    void unknownPath_is404WithNoindex() throws Exception {
        mockMvc.perform(get("/somepage"))
            .andExpect(status().isNotFound())
            .andExpect(content().string(containsString("<meta name=\"robots\" content=\"noindex\" />")))
            .andExpect(content().string(containsString("<div id=\"root\"></div>")));
        mockMvc.perform(get("/a/b/c/d")).andExpect(status().isNotFound());
        mockMvc.perform(get("/player/XX/Name/Tag")).andExpect(status().isNotFound());
    }

    @Test
    void appRoutesWithoutSearchValue_areServedButNoindex() throws Exception {
        for (String path : List.of("/admin/usage", "/checkout/success", "/oauth-callback",
                "/match/NA/NA1_123", "/live/NA/Name/Tag", "/player/puuid/NA/abc")) {
            mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<meta name=\"robots\" content=\"noindex\" />")));
        }
    }

    @Test
    void apiPaths_areNotServedTheApp() throws Exception {
        mockMvc.perform(get("/api/nope")).andExpect(status().isNotFound())
            .andExpect(content().string(not(containsString("<html"))));
        mockMvc.perform(get("/api/a/b")).andExpect(status().isNotFound())
            .andExpect(content().string(not(containsString("<html"))));
    }

    @Test
    void segments_decodesAndSkipsEmpty() {
        assertThat(SpaForwardingController.segments("/player//NA/Hide%20on%20bush/")).containsExactly("player", "NA", "Hide on bush");
        assertThat(SpaForwardingController.segments("/bad%zz")).containsExactly("bad%zz");
    }
}
