package com.krikbuzz.live.external;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExternalMatchController {

    private final ExternalMatchService service;

    public ExternalMatchController(ExternalMatchService service) {
        this.service = service;
    }

    @GetMapping("/api/external/matches")
    public ExternalMatchService.Feed matches() {
        return service.currentMatches();
    }
}
