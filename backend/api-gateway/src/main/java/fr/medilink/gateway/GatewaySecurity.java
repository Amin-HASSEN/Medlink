package fr.medilink.gateway;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
class GatewaySecurity {
    private static final Set<String> ROLES = Set.of("PATIENT", "DOCTOR", "ADMIN");

    @Bean
    SecurityWebFilterChain security(ServerHttpSecurity http, @Value("${OPENAPI_PUBLIC:true}") boolean docs) {
        var converter = new ReactiveJwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> Flux.just(new SimpleGrantedAuthority("ROLE_" + jwt.getClaimAsString("role"))));
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .cors(cors -> {})
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((exchange, ex) -> GatewayTraffic.problem(exchange, HttpStatus.UNAUTHORIZED, "Connexion requise."))
                        .accessDeniedHandler((exchange, ex) -> GatewayTraffic.problem(exchange, HttpStatus.FORBIDDEN, "Accès refusé.")))
                .authorizeExchange(routes -> {
                    routes.pathMatchers(HttpMethod.OPTIONS, "/api/**").permitAll();
                    routes.pathMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll();
                    if (docs) routes.pathMatchers(HttpMethod.GET, "/api/openapi/**").permitAll();
                    routes.pathMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout", "/api/auth/refresh",
                            "/api/auth/register", "/api/auth/doctor-requests", "/api/auth/activation",
                            "/api/auth/activation/request", "/api/auth/password/request", "/api/auth/password/reset").permitAll();
                    routes.pathMatchers("/api/auth/admin/**", "/api/records/admin/**").hasRole("ADMIN");
                    routes.pathMatchers("/api/doctors/me/**").hasRole("DOCTOR");
                    routes.pathMatchers(HttpMethod.GET, "/api/doctors", "/api/doctors/specialties",
                            "/api/doctors/{id}", "/api/doctors/{id}/slots").permitAll();
                    routes.pathMatchers("/api/doctors/specialties", "/api/doctors/specialties/**").hasRole("ADMIN");
                    routes.pathMatchers(HttpMethod.POST, "/api/appointments").hasRole("PATIENT");
                    routes.pathMatchers(HttpMethod.PATCH, "/api/appointments/{id}/status").hasAnyRole("PATIENT", "DOCTOR");
                    routes.pathMatchers(HttpMethod.POST, "/api/appointments/{id}/video").hasAnyRole("PATIENT", "DOCTOR");
                    routes.pathMatchers("/api/consents/**", "/api/consents").hasRole("PATIENT");
                    routes.pathMatchers("/api/**").authenticated();
                    routes.anyExchange().denyAll();
                })
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint((exchange, ex) -> GatewayTraffic.problem(exchange, HttpStatus.UNAUTHORIZED, "Jeton invalide ou expiré."))
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }

    @Bean
    ReactiveJwtDecoder gatewayJwt(@Value("${medilink.jwt.jwks-uri}") String uri,
                                  @Value("${medilink.jwt.issuer}") String issuer,
                                  @Value("${medilink.jwt.audience}") String audience) {
        var web = WebClient.builder().clientConnector(new ReactorClientHttpConnector(
                HttpClient.create().responseTimeout(Duration.ofSeconds(3))
                        .option(io.netty.channel.ChannelOption.CONNECT_TIMEOUT_MILLIS, 2000))).build();
        var decoder = NimbusReactiveJwtDecoder.withJwkSetUri(uri).webClient(web).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                jwt -> jwt.getAudience().contains(audience) && validIdentity(jwt)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    private boolean validIdentity(Jwt jwt) {
        String role = jwt.getClaimAsString("role");
        if (role == null || !ROLES.contains(role) || jwt.getSubject() == null) return false;
        try {
            return UUID.fromString(jwt.getSubject()).toString().equals(jwt.getSubject());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Bean
    UrlBasedCorsConfigurationSource cors(@Value("${PUBLIC_ORIGIN:http://localhost:5173}") String origin) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(origin));
        cors.setAllowedMethods(List.of("GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-ID"));
        cors.setExposedHeaders(List.of("X-Correlation-ID", "Retry-After"));
        cors.setAllowCredentials(true);
        cors.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }
}
