package fr.medilink.core;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@Import(ApiErrors.class)
public class WebSupport {
    public static final String CORRELATION = "X-Correlation-ID";
    private static final Set<String> ROLES = Set.of("PATIENT", "DOCTOR", "ADMIN");

    @Bean
    io.swagger.v3.oas.models.OpenAPI openApi(@Value("${spring.application.name}") String service) {
        return new io.swagger.v3.oas.models.OpenAPI()
                .info(new io.swagger.v3.oas.models.info.Info().title("MediLink · " + service).version("v1"))
                .servers(List.of(new io.swagger.v3.oas.models.servers.Server().url("/")))
                .components(new io.swagger.v3.oas.models.Components().addSecuritySchemes("bearerAuth",
                        new io.swagger.v3.oas.models.security.SecurityScheme()
                                .type(io.swagger.v3.oas.models.security.SecurityScheme.Type.HTTP)
                                .scheme("bearer").bearerFormat("JWT")));
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${medilink.jwt.jwks-uri}") String uri,
                          @Value("${medilink.jwt.issuer}") String issuer,
                          @Value("${medilink.jwt.audience}") String audience) {
        var client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(2)).build();
        var factory = new org.springframework.http.client.JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(java.time.Duration.ofSeconds(3));
        var decoder = NimbusJwtDecoder.withJwkSetUri(uri)
                .restOperations(new org.springframework.web.client.RestTemplate(factory)).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                jwt -> jwt.getAudience().contains(audience) && validIdentity(jwt)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    private static boolean validIdentity(Jwt jwt) {
        String subject = jwt.getSubject();
        String role = jwt.getClaimAsString("role");
        if (subject == null || role == null || !ROLES.contains(role)) return false;
        try {
            return UUID.fromString(subject).toString().equals(subject);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> List.of(new SimpleGrantedAuthority("ROLE_" + role(jwt))));
        return converter;
    }

    public static String role(Jwt jwt) {
        return jwt.getClaimAsString("role");
    }

    public static String correlation() {
        String id = MDC.get("correlationId");
        return id == null ? UUID.randomUUID().toString() : id;
    }

    @Bean
    OncePerRequestFilter correlationFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                String incoming = request.getHeader(CORRELATION);
                String id = incoming != null && incoming.matches("[A-Za-z0-9_-]{1,64}")
                        ? incoming : UUID.randomUUID().toString();
                response.setHeader(CORRELATION, id);
                try (var ignored = MDC.putCloseable("correlationId", id)) {
                    chain.doFilter(request, response);
                }
            }
        };
    }

    public static void require(boolean condition, HttpStatus status, String message) {
        if (!condition) throw new org.springframework.web.server.ResponseStatusException(status, message);
    }
}
