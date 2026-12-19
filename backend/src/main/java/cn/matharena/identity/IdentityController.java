package cn.matharena.identity;

import cn.matharena.identity.Identity.*;
import cn.matharena.shared.Api;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class IdentityController {
    private final IdentityService service;
    private final boolean secure;
    @Value("${MA_COOKIE_NAME:ma_refresh}")
    private String cookieName;

    IdentityController(IdentityService service, @Value("${ma.cookie-secure}") boolean secure) {
        this.service = service;
        this.secure = secure;
    }

    @PostMapping("/auth/register")
    Api<?> register(@Valid @RequestBody Registration form) {
        service.register(form, Role.STUDENT);
        return Api.ok(Map.of("accepted", true));
    }

    @PostMapping("/auth/login")
    ResponseEntity<?> login(@Valid @RequestBody Credentials form) {
        return issue(service.login(form));
    }

    @PostMapping("/auth/refresh")
    ResponseEntity<?> refresh(@CookieValue(name="${MA_COOKIE_NAME:ma_refresh}", required=false) String value) {
        return issue(service.refresh(value));
    }

    private ResponseEntity<?> issue(Issued pair) {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(pair.refresh(), Tokens.REFRESH_SECONDS))
                .body(Api.ok(pair.token()));
    }

    private String cookie(String value, long seconds) {
        return ResponseCookie.from(cookieName, value).path("/api/v1/auth")
                .httpOnly(true).secure(secure).sameSite("Strict").maxAge(seconds).build().toString();
    }

    @PostMapping("/auth/logout")
    ResponseEntity<?> logout(@CookieValue(name="${MA_COOKIE_NAME:ma_refresh}", required=false) String value) {
        service.logout(value);
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", 0))
                .body(Api.ok(Map.of("accepted", true)));
    }

    @GetMapping("/auth/config")
    Api<?> capabilities() {
        return Api.ok(Map.of("enabled", false, "ragReady", false, "reason", "AI 辅导尚未启用"));
    }

    @GetMapping("/me")
    Api<Me> me(@AuthenticationPrincipal Principal p) {
        return Api.ok(service.me(p.userId()));
    }

    @PutMapping("/me/profile")
    Api<Me> profile(@AuthenticationPrincipal Principal p, @Valid @RequestBody Nickname name) {
        return Api.ok(service.save(p.userId(), name.nickname(), null));
    }

    @PutMapping("/me/goal")
    Api<Goal> goal(@AuthenticationPrincipal Principal p, @Valid @RequestBody Goal goal) {
        return Api.ok(service.save(p.userId(), null, goal).goal());
    }

    @PutMapping("/me/settings")
    Api<Me> settings(@AuthenticationPrincipal Principal p, @Valid @RequestBody Settings form) {
        return Api.ok(service.save(p.userId(), form.nickname(), form.goal()));
    }

    @PostMapping("/me/checkins")
    Api<Checkin> checkin(@AuthenticationPrincipal Principal p) {
        return Api.ok(service.checkin(p.userId()));
    }

    @GetMapping("/me/checkins")
    Api<?> calendar(@AuthenticationPrincipal Principal p, @RequestParam LocalDate from, @RequestParam LocalDate to) {
        return Api.ok(service.calendar(p.userId(), from, to));
    }

    @GetMapping("/admin/overview")
    Api<?> overview(@AuthenticationPrincipal Principal p) {
        return Api.ok(Map.of("students", service.students(p.userId())));
    }
}
