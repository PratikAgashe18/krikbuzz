package com.krikbuzz.live.external;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalMatchServiceTest {

    @Test
    void readsScoresAndLiveState() {
        var root = new ObjectMapper().readTree("""
                {"data":[{"id":"1","name":"A vs B","matchStarted":true,"matchEnded":false,
                  "score":[{"r":120,"w":3,"o":14.2,"inning":"A Inning 1"}]}]}""");

        var match = ExternalMatchService.parse(root).get(0);

        assertTrue(match.live());
        assertEquals(120, match.scores().get(0).runs());
    }

    @Test
    void makesNoCallWithoutKey() {
        var feed = new ExternalMatchService("", new ObjectMapper()).currentMatches();

        assertEquals(false, feed.configured());
        assertTrue(feed.matches().isEmpty());
    }
}
