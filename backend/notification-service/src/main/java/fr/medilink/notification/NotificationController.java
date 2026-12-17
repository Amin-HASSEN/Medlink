package fr.medilink.notification;

import static fr.medilink.core.WebSupport.require;

import fr.medilink.core.ApiSecurity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
class NotificationController {
    private final NotificationRepository notifications;
    private final JdbcTemplate db;

    NotificationController(NotificationRepository notifications, JdbcTemplate db) {
        this.notifications = notifications;
        this.db = db;
    }

    @GetMapping
    ResponseEntity<List<Notification.View>> list(@AuthenticationPrincipal Jwt jwt,
                                                 @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notifications
                .findByRecipientIdOrderByCreatedAtDesc(jwt.getSubject(), PageRequest.of(page, 100))
                .stream().map(Notification::view).toList());
    }

    @PatchMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        int rows = db.update("""
                UPDATE notifications SET read_at=COALESCE(read_at,CURRENT_TIMESTAMP(6))
                WHERE id=? AND recipient_id=?
                """, id.toString(), jwt.getSubject());
        require(rows != 0, HttpStatus.NOT_FOUND, "Notification introuvable.");
    }

    @Configuration(proxyBeanMethods = false)
    static class Security {
        @Bean
        SecurityFilterChain notificationSecurity(HttpSecurity http, JwtAuthenticationConverter converter) throws Exception {
            return ApiSecurity.stateless(http, converter, new String[0]);
        }
    }
}
