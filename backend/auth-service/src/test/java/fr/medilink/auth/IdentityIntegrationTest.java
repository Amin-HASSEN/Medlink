package fr.medilink.auth;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class IdentityIntegrationTest {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");
    @TempDir static Path keys;
    @Autowired IdentityService identity;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry p) {
        p.add("DB_URL", MYSQL::getJdbcUrl);
        p.add("DB_USER", MYSQL::getUsername);
        p.add("DB_PASSWORD", MYSQL::getPassword);
        p.add("JWT_GENERATE_KEY", () -> true);
        p.add("JWT_KEY_FILE", () -> keys.resolve("signing.pk8").toString());
    }

    @Test
    void requiresActivationAndRevokesRotatedFamilyOnReplay() {
        String email = "p@example.test";
        String password = "MediLink-test-password";
        var action = identity.register(new AuthController.Registration(email, "Patient", password, "irrelevant"), false);
        assertThatThrownBy(() -> identity.login(email, password)).isInstanceOf(ResponseStatusException.class);
        identity.applyAction(action.secret(), "activation", null);
        var first = identity.login(email, password);
        assertThat(first.account().role()).isEqualTo("PATIENT");
        var next = identity.rotate(first.refreshToken());
        assertThat(next).isNotNull();
        assertThat(identity.rotate(first.refreshToken())).isNull();
        assertThat(identity.rotate(next.refreshToken())).isNull();
    }

    @Test
    void verifiedDoctorRequiresApprovalAndPatientCannotListUsers() throws Exception {
        String password = "MediLink-test-password";
        var action = identity.register(new AuthController.Registration("d@example.test", "Médecin", password, "123456"), true);
        identity.applyAction(action.secret(), "activation", null);
        assertThatThrownBy(() -> identity.login(action.address(), password)).isInstanceOf(ResponseStatusException.class);
        var doctor = identity.list(0).stream().filter(a -> a.email().equals(action.address())).findFirst().orElseThrow();
        identity.changeStatus(doctor.id(), "ACTIVE");
        assertThat(identity.login(action.address(), password).account().role()).isEqualTo("DOCTOR");
        mvc.perform(get("/api/auth/admin/users").with(jwt()
                        .jwt(j -> j.subject(UUID.randomUUID().toString()).claim("role", "PATIENT"))
                        .authorities(new SimpleGrantedAuthority("ROLE_PATIENT"))))
                .andExpect(status().isForbidden());
    }
}
