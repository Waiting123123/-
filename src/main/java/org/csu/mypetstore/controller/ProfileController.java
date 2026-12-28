package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.csu.mypetstore.service.CartService;
import org.csu.mypetstore.service.ProfileService;
import org.csu.mypetstore.service.ProfileService.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

@Controller
@RequestMapping("/profile")
public class ProfileController {
    private static final Set<String> FIELDS = Set.of("_csrf", "displayName", "email", "phone");
    private final ProfileService profiles;
    private final CartService carts;

    public ProfileController(ProfileService profiles, CartService carts) {
        this.profiles = profiles;
        this.carts = carts;
    }

    @GetMapping
    public String view(@SessionAttribute("customerId") long id,
                       @SessionAttribute("customerVersion") LocalDateTime version,
                       @RequestAttribute String customerName, @RequestParam Map<String, String> params, Model model) {
        if (!params.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return render(id, customerName, profiles.read(id, version), Map.of(), model);
    }

    @PostMapping
    public String save(@SessionAttribute("customerId") long id,
                       @SessionAttribute("customerVersion") LocalDateTime version,
                       @RequestAttribute String customerName, @RequestParam MultiValueMap<String, String> fields,
                       HttpSession session, HttpServletResponse response, Model model, RedirectAttributes flash) {
        if (!FIELDS.containsAll(fields.keySet())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!fields.keySet().containsAll(FIELDS) || fields.values().stream().anyMatch(values -> values.size() != 1)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var profile = new Profile(fields.getFirst("displayName"), fields.getFirst("email"), fields.getFirst("phone"));
        var errors = profile.errors();
        if (!errors.isEmpty()) {
            response.setStatus(400);
            return render(id, customerName, profile, errors, model);
        }
        session.setAttribute(CustomerSession.VERSION, profiles.save(id, version, profile));
        flash.addFlashAttribute("notice", "个人资料已保存。");
        return "redirect:/profile";
    }

    private String render(long id, String name, Profile profile, Map<String, String> errors, Model model) {
        model.addAttribute("profileActive", true);
        model.addAttribute("customerName", name);
        model.addAttribute("cartCount", carts.count(id));
        model.addAttribute("profile", profile);
        model.addAttribute("errors", errors);
        return "EditProfile";
    }

    @ExceptionHandler(ProfileService.Forbidden.class)
    public void forbidden(HttpServletResponse response) throws java.io.IOException {
        response.sendError(403);
    }
}
