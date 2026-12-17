package fr.medilink.appointment;

import fr.medilink.core.ApiSecurity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;

@RestController
class SchedulingController {
    private final SchedulingService scheduling;

    SchedulingController(SchedulingService scheduling) {
        this.scheduling = scheduling;
    }

    @GetMapping("/api/doctors")
    List<SchedulingService.Profile> directory(@RequestParam(defaultValue = "") @Size(max = 120) String q,
                                              @RequestParam(required = false) UUID specialty,
                                              @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return scheduling.directory(q, specialty == null ? "" : specialty.toString(), page);
    }

    @GetMapping("/api/doctors/{id}")
    SchedulingService.Profile profile(@PathVariable UUID id) {
        return scheduling.profile(id.toString(), true);
    }

    @GetMapping("/api/doctors/{id}/slots")
    List<SchedulingService.Slot> available(@PathVariable UUID id) {
        return scheduling.slots(id.toString(), true);
    }

    @GetMapping("/api/doctors/me/profile")
    @PreAuthorize("hasRole('DOCTOR')")
    SchedulingService.Profile myProfile(@AuthenticationPrincipal Jwt jwt) {
        return scheduling.profile(jwt.getSubject(), false);
    }

    @PutMapping("/api/doctors/me/profile")
    @PreAuthorize("hasRole('DOCTOR')")
    SchedulingService.Profile saveDoctor(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DoctorInput input) {
        return scheduling.updateDoctor(jwt.getSubject(), input);
    }

    @GetMapping("/api/doctors/me/availability")
    @PreAuthorize("hasRole('DOCTOR')")
    List<SchedulingService.Slot> mySlots(@AuthenticationPrincipal Jwt jwt) {
        return scheduling.slots(jwt.getSubject(), false);
    }

    @PostMapping("/api/doctors/me/availability")
    @PreAuthorize("hasRole('DOCTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    SchedulingService.Slot addSlot(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SlotInput input) {
        return scheduling.addSlot(jwt.getSubject(), input.startsAt(), input.endsAt());
    }

    @DeleteMapping("/api/doctors/me/availability/{slot}")
    @PreAuthorize("hasRole('DOCTOR')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteSlot(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID slot) {
        scheduling.deleteSlot(jwt.getSubject(), slot.toString());
    }

    @GetMapping("/api/doctors/specialties")
    List<SchedulingService.Specialty> specialties() {
        return scheduling.specialties();
    }

    @PostMapping("/api/doctors/specialties")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    SchedulingService.Specialty createSpecialty(@Valid @RequestBody SpecialtyInput input) {
        return scheduling.saveSpecialty(null, input.name());
    }

    @PutMapping("/api/doctors/specialties/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    SchedulingService.Specialty rename(@PathVariable UUID id, @Valid @RequestBody SpecialtyInput input) {
        return scheduling.saveSpecialty(id.toString(), input.name());
    }

    @DeleteMapping("/api/doctors/specialties/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteSpecialty(@PathVariable UUID id) {
        scheduling.removeSpecialty(id.toString());
    }

    @PostMapping("/api/appointments")
    @PreAuthorize("hasRole('PATIENT')")
    @ResponseStatus(HttpStatus.CREATED)
    Appointment.View book(@AuthenticationPrincipal Jwt jwt, @RequestHeader("Idempotency-Key") UUID key,
                          @Valid @RequestBody Booking input) {
        return scheduling.book(jwt.getSubject(), key.toString(), input.doctorId().toString(), input.slotId().toString());
    }

    @GetMapping("/api/appointments")
    List<Appointment.View> appointments(@AuthenticationPrincipal Jwt jwt,
                                       @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return scheduling.list(jwt, page);
    }

    @PatchMapping("/api/appointments/{id}/status")
    @PreAuthorize("hasAnyRole('PATIENT','DOCTOR')")
    Appointment.View status(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Transition input) {
        return scheduling.change(jwt, id.toString(), input.status());
    }

    @PostMapping("/api/appointments/{id}/video")
    @PreAuthorize("hasAnyRole('PATIENT','DOCTOR')")
    ResponseEntity<VideoService.Join> join(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(scheduling.join(id.toString(), jwt));
    }

    @GetMapping("/internal/care/{patient}")
    @PreAuthorize("hasRole('DOCTOR')")
    Map<String, Boolean> care(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID patient) {
        return Map.of("authorized", scheduling.hasCare(jwt.getSubject(), patient.toString()));
    }

    record Booking(@NotNull UUID doctorId, @NotNull UUID slotId) {}
    record Transition(@NotNull Appointment.Status status) {}
    record SlotInput(@NotNull Instant startsAt, @NotNull Instant endsAt) {}
    record DoctorInput(@NotBlank @Size(max = 100) String name, @NotNull UUID specialtyId,
                       @NotBlank @Size(max = 120) String clinic, @NotBlank @Size(max = 100) String city,
                       @NotNull @Size(max = 1000) String bio, boolean listed) {}
    record SpecialtyInput(@NotBlank @Size(max = 100) String name) {}

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class Security {
        @Bean
        SecurityFilterChain appointmentSecurity(HttpSecurity http, JwtAuthenticationConverter converter) throws Exception {
            return ApiSecurity.stateless(http, converter,
                    new String[]{"/api/doctors", "/api/doctors/specialties", "/api/doctors/{id}", "/api/doctors/{id}/slots"});
        }
    }
}
