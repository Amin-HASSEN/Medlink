package fr.medilink.record;

import static fr.medilink.core.WebSupport.require;
import static org.springframework.http.HttpStatus.*;

import fr.medilink.core.ApiSecurity;
import fr.medilink.core.WebSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;

@RestController
class RecordController {
    private final Records records;
    private final RecordAudit audit;
    private final JdbcTemplate db;

    RecordController(Records records, RecordAudit audit, JdbcTemplate db) {
        this.records = records;
        this.audit = audit;
        this.db = db;
    }

    @GetMapping("/api/records/patients/{patient}")
    ResponseEntity<List<Records.Summary>> records(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request,
                                                 @PathVariable UUID patient,
                                                 @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return privateResponse(records.list(jwt, access(jwt, request, false), patient.toString(), page));
    }

    @GetMapping("/api/records/patients/{patient}/{id}")
    ResponseEntity<Records.Detail> read(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request,
                                        @PathVariable UUID patient, @PathVariable UUID id) {
        return privateResponse(records.read(jwt, access(jwt, request, false), patient.toString(), id.toString()));
    }

    @PostMapping("/api/records/patients/{patient}")
    ResponseEntity<Records.Detail> create(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request,
                                          @PathVariable UUID patient, @Valid @RequestBody Input input) {
        return ResponseEntity.status(CREATED).cacheControl(CacheControl.noStore())
                .body(records.create(jwt, access(jwt, request, false), patient.toString(), input));
    }

    @PutMapping("/api/records/patients/{patient}/{id}")
    ResponseEntity<Records.Detail> update(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request,
                                          @PathVariable UUID patient, @PathVariable UUID id, @Valid @RequestBody Input input) {
        return privateResponse(records.update(jwt, access(jwt, request, false), patient.toString(), id.toString(), input));
    }

    @DeleteMapping("/api/records/patients/{patient}/{id}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request,
                                @PathVariable UUID patient, @PathVariable UUID id) {
        records.delete(jwt, access(jwt, request, false), patient.toString(), id.toString());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/api/records/patients/{patient}/hospital-import")
    ResponseEntity<Records.Detail> importReference(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request,
                                                   @PathVariable UUID patient) {
        return ResponseEntity.status(CREATED).cacheControl(CacheControl.noStore())
                .body(records.hospitalReference(jwt, access(jwt, request, true), patient.toString()));
    }

    @GetMapping("/api/records/admin/audit")
    @PreAuthorize("hasRole('ADMIN')")
    ResponseEntity<List<RecordAudit.View>> audit(@RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return privateResponse(audit.list(page));
    }

    @GetMapping("/api/consents")
    @PreAuthorize("hasRole('PATIENT')")
    ResponseEntity<List<Consent>> consents(@AuthenticationPrincipal Jwt jwt) {
        return privateResponse(db.query("""
                SELECT doctor_id,expires_at,active FROM consents WHERE patient_id=? ORDER BY changed_at DESC LIMIT 200
                """, (r,n) -> new Consent(r.getString(1), r.getTimestamp(2).toInstant(),
                r.getBoolean(3) && r.getTimestamp(2).toInstant().isAfter(Instant.now())), jwt.getSubject()));
    }

    @PutMapping("/api/consents/{doctor}")
    @PreAuthorize("hasRole('PATIENT')")
    Consent grant(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID doctor, @Valid @RequestBody ConsentInput input) {
        Instant now = Instant.now();
        Instant expires = input.expiresAt();
        require(expires.isAfter(now) && expires.isBefore(now.plus(365, ChronoUnit.DAYS)), BAD_REQUEST,
                "Le consentement doit expirer dans les douze prochains mois.");
        db.update("""
                INSERT INTO consents (patient_id,doctor_id,expires_at,active) VALUES (?,?,?,TRUE)
                ON DUPLICATE KEY UPDATE expires_at=?,active=TRUE,changed_at=CURRENT_TIMESTAMP(6)
                """, jwt.getSubject(), doctor.toString(), Timestamp.from(expires), Timestamp.from(expires));
        return new Consent(doctor.toString(), expires, true);
    }

    @DeleteMapping("/api/consents/{doctor}")
    @PreAuthorize("hasRole('PATIENT')")
    @ResponseStatus(NO_CONTENT)
    void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID doctor) {
        db.update("UPDATE consents SET active=FALSE,changed_at=CURRENT_TIMESTAMP(6) WHERE patient_id=? AND doctor_id=?",
                jwt.getSubject(), doctor.toString());
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static RecordAudit.Access access(Jwt jwt, HttpServletRequest request, boolean hospital) {
        String role = WebSupport.role(jwt);
        String upstream = request.getHeader("X-Medilink-Audit-IP");
        String ip = upstream != null && upstream.matches("[0-9A-Fa-f:.]{1,45}") ? upstream : request.getRemoteAddr();
        String purpose = hospital ? "HOSPITAL_IMPORT" : switch (role) {
            case "PATIENT" -> "PATIENT_SELF_SERVICE";
            case "DOCTOR" -> "CLINICAL_CARE";
            default -> "UNKNOWN";
        };
        return new RecordAudit.Access(jwt.getSubject(), role, ip, purpose);
    }

    record Input(@NotNull MedicalRecord.Kind kind, @NotBlank @Size(max = 160) String title,
                 @Size(max = 10000) String text, @Size(max = 140) String filename, @Size(max = 2_000_000) String base64) {}
    record ConsentInput(@NotNull Instant expiresAt) {}
    record Consent(String doctorId, Instant expiresAt, boolean active) {}

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class Security {
        @Bean
        SecurityFilterChain recordSecurity(HttpSecurity http, JwtAuthenticationConverter converter) throws Exception {
            return ApiSecurity.stateless(http, converter, new String[0]);
        }
    }
}
