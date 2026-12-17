package fr.medilink.auth;

import static fr.medilink.core.WebSupport.require;
import static org.springframework.http.HttpStatus.*;

import fr.medilink.core.ApiSecurity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;

@RestController
class AuthController {
    private static final String COOKIE = "medilink_refresh";
    private final IdentityService identity;
    private final Tokens tokens;
    private final JavaMailSender sender;
    private final String from;
    private final String origin;
    private final boolean secure;

    AuthController(IdentityService identity, Tokens tokens, JavaMailSender sender,
                   @Value("${SMTP_FROM:no-reply@medilink.test}") String from,
                   @Value("${PUBLIC_ORIGIN:http://localhost:5173}") String origin,
                   @Value("${COOKIE_SECURE:true}") boolean secure) {
        this.identity = identity;
        this.tokens = tokens;
        this.sender = sender;
        this.from = from;
        this.origin = origin;
        this.secure = secure;
    }

    @GetMapping("/internal/jwks")
    Map<String, Object> jwks() {
        return tokens.jwks();
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(ACCEPTED)
    void register(@RequestBody @Valid Registration input) {
        send(identity.register(input, false));
    }

    @PostMapping("/api/auth/doctor-requests")
    @ResponseStatus(ACCEPTED)
    void doctor(@RequestBody @Valid Registration input) {
        send(identity.register(input, true));
    }

    @PostMapping("/api/auth/activation/request")
    @ResponseStatus(ACCEPTED)
    void activation(@RequestBody @Valid Address input) {
        send(identity.requestAction(input.email(), "activation"));
    }

    @PostMapping("/api/auth/password/request")
    @ResponseStatus(ACCEPTED)
    void reset(@RequestBody @Valid Address input) {
        send(identity.requestAction(input.email(), "reset"));
    }

    @PostMapping("/api/auth/activation")
    @ResponseStatus(NO_CONTENT)
    void activate(@RequestBody @Valid Action input) {
        identity.applyAction(input.token(), "activation", null);
    }

    @PostMapping("/api/auth/password/reset")
    @ResponseStatus(NO_CONTENT)
    void resetPassword(@RequestBody @Valid Action input) {
        identity.applyAction(input.token(), "reset", input.password());
    }

    @PostMapping("/api/auth/login")
    ResponseEntity<SessionView> login(@RequestHeader(name = "Origin", required = false) String suppliedOrigin,
                                      @RequestBody @Valid Login input) {
        checkOrigin(suppliedOrigin);
        return session(identity.login(input.email(), input.password()));
    }

    @PostMapping("/api/auth/refresh")
    ResponseEntity<SessionView> refresh(@RequestHeader(name = "Origin", required = false) String suppliedOrigin,
                                         @CookieValue(name = COOKIE, required = false) String secret) {
        checkOrigin(suppliedOrigin);
        var renewed = identity.rotate(secret);
        if (renewed == null) {
            return ResponseEntity.status(UNAUTHORIZED).header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                    .cacheControl(CacheControl.noStore()).build();
        }
        return session(renewed);
    }

    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(@RequestHeader(name = "Origin", required = false) String suppliedOrigin,
                                @CookieValue(name = COOKIE, required = false) String secret) {
        checkOrigin(suppliedOrigin);
        identity.logout(secret);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @GetMapping("/api/auth/me")
    Account.View me(@AuthenticationPrincipal Jwt jwt) {
        return identity.profile(jwt.getSubject());
    }

    @PatchMapping("/api/auth/me")
    Account.View update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Name input) {
        return identity.update(jwt.getSubject(), input.name());
    }

    @GetMapping("/api/auth/admin/users")
    @PreAuthorize("hasRole('ADMIN')")
    List<Account.View> users(@RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return identity.list(page);
    }

    @PatchMapping("/api/auth/admin/users/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    Account.View status(@PathVariable UUID id, @RequestBody @Valid Status input) {
        return identity.changeStatus(id.toString(), input.status());
    }

    private void checkOrigin(String suppliedOrigin) {
        require(origin.equals(suppliedOrigin), FORBIDDEN, "Origine de la requête refusée.");
    }

    private ResponseEntity<SessionView> session(IdentityService.Session session) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(session.refreshToken(), Duration.between(Instant.now(), session.expiresAt())))
                .body(new SessionView(session.accessToken(), session.account()));
    }

    private String cookie(String value, Duration lifetime) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(secure).sameSite("Strict")
                .path("/api/auth").maxAge(lifetime).build().toString();
    }

    private void send(IdentityService.MailAction action) {
        if (action == null) return;
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(action.address());
        boolean activation = action.purpose().equals("activation");
        message.setSubject(activation ? "Activez votre compte MediLink" : "Réinitialisez votre mot de passe MediLink");
        message.setText("Ce lien est valable 30 minutes.\n\n" + origin
                + (activation ? "/activation#" : "/mot-de-passe#") + action.secret());
        try {
            sender.send(message);
        } catch (MailException ex) {
            LoggerFactory.getLogger(AuthController.class).warn("Identity email delivery failed ({})", ex.getClass().getSimpleName());
        }
    }

    record Registration(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 100) String name,
                        @NotBlank @Size(min = 12, max = 72) String password, @Size(max = 60) String professionalNumber) {}
    record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}
    record Address(@NotBlank @Email @Size(max = 254) String email) {}
    record Action(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token, @Size(max = 72) String password) {}
    record Name(@NotBlank @Size(max = 100) String name) {}
    record Status(@NotBlank @Size(max = 24) String status) {}
    record SessionView(String accessToken, Account.View account) {}

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class Security {
        @Bean
        SecurityFilterChain authSecurity(HttpSecurity http, JwtAuthenticationConverter converter) throws Exception {
            return ApiSecurity.stateless(http, converter, new String[]{"/internal/jwks"},
                    "/api/auth/register", "/api/auth/doctor-requests", "/api/auth/login", "/api/auth/refresh",
                    "/api/auth/logout", "/api/auth/activation/request", "/api/auth/activation",
                    "/api/auth/password/request", "/api/auth/password/reset");
        }
    }
}
