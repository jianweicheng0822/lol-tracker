package com.jw.backend.roast;

import com.jw.backend.region.RiotRegion;
import com.jw.backend.repository.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.Optional;

/**
 * "Who threw?" on the match page. Free, but only for logged-in users; new AI verdicts are limited
 * per user and per day in {@link RoastService}. POST because it may create one, and so crawlers don't trigger it.
 */
@RestController
@RequestMapping("/api/roast")
public class RoastController {

    private final RoastService roastService;
    private final AppUserRepository users;

    public RoastController(RoastService roastService, AppUserRepository users) {
        this.roastService = roastService;
        this.users = users;
    }

    @PostMapping
    public RoastDto roast(@RequestParam String matchId, @RequestParam RiotRegion region,
                          @RequestParam(required = false) String puuid, Principal principal) {
        // By account id, not username: changing the name must not give someone a fresh allowance
        String user = Optional.ofNullable(principal).flatMap(p -> users.findByUsername(p.getName()))
                .map(u -> "user-" + u.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Log in to use this."));
        // Only the exact spelling Riot uses: "na1_1" or "NA1_01" would be judged, and paid for, again
        if (!matchId.matches("[A-Z]{2,4}\\d?_[1-9]\\d{0,14}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid match ID");
        }
        return roastService.roast(matchId, region, puuid, user);
    }
}
