package fr.medilink.gateway;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.util.unit.DataSize;

@Configuration(proxyBeanMethods = false)
class GatewayRoutes {
    @Bean
    RouteLocator medilinkRoutes(RouteLocatorBuilder builder,
                                @Value("${AUTH_URL:http://localhost:8081}") URI auth,
                                @Value("${APPOINTMENT_URL:http://localhost:8082}") URI appointments,
                                @Value("${RECORD_URL:http://localhost:8083}") URI records,
                                @Value("${NOTIFICATION_URL:http://localhost:8084}") URI notifications,
                                @Value("${OPENAPI_PUBLIC:true}") boolean docs) {
        var routes = builder.routes();
        backend(routes, "auth", auth, "/api/auth", "/api/auth/**");
        backend(routes, "appointments", appointments, "/api/appointments", "/api/appointments/**", "/api/doctors", "/api/doctors/**");
        backend(routes, "records", records, "/api/records", "/api/records/**", "/api/consents", "/api/consents/**");
        backend(routes, "notifications", notifications, "/api/notifications", "/api/notifications/**");
        if (docs) {
            documentation(routes, "auth", auth);
            documentation(routes, "appointments", appointments);
            documentation(routes, "records", records);
            documentation(routes, "notifications", notifications);
        }
        return routes.build();
    }

    private void backend(RouteLocatorBuilder.Builder routes, String name, URI url, String... paths) {
        routes.route(name, r -> r.path(paths).filters(f -> f
                .setRequestSize(DataSize.ofMegabytes(3))
                .circuitBreaker(c -> c.setName(name).setFallbackUri("forward:/gateway-unavailable")))
                .uri(url));
    }

    private void documentation(RouteLocatorBuilder.Builder routes, String name, URI url) {
        routes.route("openapi-" + name, r -> r.path("/api/openapi/" + name).and().method(HttpMethod.GET)
                .filters(f -> f.setPath("/v3/api-docs")).uri(url));
    }
}
