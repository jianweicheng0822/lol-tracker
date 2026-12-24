package com.jw.backend.roast;

import com.jw.backend.region.RiotRegion;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;

/**
 * "Who threw?" on the match page. Free, but only for logged-in users; new AI verdicts are limited
 * per user and per day in {@link RoastService}. POST because it may create one, and so crawlers don't trigger it.
 */
@RestController
@RequestMapping("/api/roast")
public class RoastController {

    private final RoastService roastService;

    public RoastController(RoastService roastService) {
        this.roastService = roastService;
    }

    @PostMapping
    public RoastDto roast(@RequestParam String matchId, @RequestParam RiotRegion region,
                          @RequestParam(required = false) String puuid, Principal principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Log in to use this.");
        if (!matchId.matches("[A-Za-z0-9]{1,10}_\\d{1,20}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid match ID");
        }
        return roastService.roast(matchId, region, puuid, principal.getName());
    }
}
