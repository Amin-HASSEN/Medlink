package fr.medilink.core;

import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

public final class ApiSecurity {
    private ApiSecurity() {}

    public static SecurityFilterChain stateless(HttpSecurity http, JwtAuthenticationConverter converter,
                                                 String[] publicGets, String... publicPosts) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(routes -> {
                    routes.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/v3/api-docs").permitAll();
                    if (publicGets.length > 0) routes.requestMatchers(HttpMethod.GET, publicGets).permitAll();
                    if (publicPosts.length > 0) routes.requestMatchers(HttpMethod.POST, publicPosts).permitAll();
                    routes.anyRequest().authenticated();
                })
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }
}
