package org.csu.mypetstore.controller;

import org.csu.mypetstore.dto.UserReadResult;
import org.csu.mypetstore.service.UserService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.SessionAttribute;
import org.springframework.web.server.ResponseStatusException;

@Controller
@Profile("dev")
public class UserDemoController {

    private final UserService userService;

    public UserDemoController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping(value = "/demo/user", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<UserReadResult> findByUsername(
            @SessionAttribute("customerId") long id,
            @RequestParam(name = "username", defaultValue = "alice") String username) {
        return ResponseEntity.ok(ownUser(id, username));
    }

    private UserReadResult ownUser(long id, String username) {
        return userService.findByUsername(username).filter(user -> user.id() == id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping(value = "/demo/user/page", produces = MediaType.TEXT_HTML_VALUE)
    public String userPage(
            @SessionAttribute("customerId") long id,
            @RequestParam(name = "username", defaultValue = "alice") String username,
            Model model) {
        UserReadResult user = ownUser(id, username);

        model.addAttribute("message", "Thymeleaf 初始化成功！");
        model.addAttribute("user", user);
        model.addAttribute("username", username);
        return "demo/user";
    }
}
