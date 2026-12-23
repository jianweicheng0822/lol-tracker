package com.jw.backend.roast;

import com.jw.backend.region.RiotRegion;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * "Who threw?" on the match page. Open to everyone; new AI verdicts are limited per visitor and
 * per day in {@link RoastService}. POST because it may create one, and so crawlers don't trigger it.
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
                          @RequestParam(required = false) String puuid, HttpServletRequest request) {
        if (!matchId.matches("[A-Za-z0-9]{1,10}_\\d{1,20}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid match ID");
        }
        return roastService.roast(matchId, region, puuid, request.getRemoteAddr());
    }
}
