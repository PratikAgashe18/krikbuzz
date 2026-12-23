package com.krikbuzz.live.common;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Forwards clean Next.js static export routes (with or without trailing slash) to their
 * generated index.html files so Spring Boot serves frontend, /api, and /ws on one origin.
 */
@Controller
public class StaticPageController {

    @GetMapping("/")
    public String home() {
        return "forward:/index.html";
    }

    @GetMapping({"/login", "/login/"})
    public String login() {
        return "forward:/login/index.html";
    }

    @GetMapping({"/signup", "/signup/"})
    public String signup() {
        return "forward:/signup/index.html";
    }

    @GetMapping({"/matches/demo", "/matches/demo/"})
    public String demoMatch() {
        return "forward:/matches/demo/index.html";
    }

    @GetMapping({"/match", "/match/"})
    public String matchQuery() {
        return "forward:/match/index.html";
    }
}
