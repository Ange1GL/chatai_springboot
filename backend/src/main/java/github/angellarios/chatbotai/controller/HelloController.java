package github.angellarios.chatbotai.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** GET /hello (without the .html) shows the static page src/main/resources/static/hello.html. */
@Controller
public class HelloController {

    @GetMapping("/hello")
    public String hello() {
        return "forward:/hello.html";
    }
}
