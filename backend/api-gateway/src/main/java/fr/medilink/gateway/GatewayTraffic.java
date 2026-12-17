package fr.medilink.gateway;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class GatewayTraffic implements WebFilter {
    private static final String CORRELATION = "X-Correlation-ID";
    private static final Set<String> AUTH_FORMS = Set.of("/api/auth/login", "/api/auth/register", "/api/auth/doctor-requests",
            "/api/auth/activation", "/api/auth/activation/request", "/api/auth/password/request", "/api/auth/password/reset");
    private final Cache<String, Budget> clients = Caffeine.newBuilder()
            .maximumSize(50_000).expireAfterAccess(Duration.ofMinutes(10)).build();
    private final String trustedProxy;

    GatewayTraffic(@Value("${TRUSTED_PROXY_IP:}") String trustedProxy) {
        this.trustedProxy = trustedProxy;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String correlation = UUID.randomUUID().toString();
        exchange.getResponse().getHeaders().set(CORRELATION, correlation);
        exchange.getResponse().getHeaders().set("Cache-Control", "no-store");
        exchange.getResponse().getHeaders().set("Referrer-Policy", "no-referrer");
        var request = exchange.getRequest();
        String path = request.getPath().pathWithinApplication().value();
        if (!path.startsWith("/api/") && !path.startsWith("/actuator/health")) {
            return problem(exchange, HttpStatus.NOT_FOUND, "Route introuvable.");
        }
        InetSocketAddress remote = request.getRemoteAddress();
        String ip = remote == null || remote.getAddress() == null ? "0.0.0.0" : remote.getAddress().getHostAddress();
        String proxiedIp = request.getHeaders().getFirst("X-Medilink-Client-IP");
        if (ip.equals(trustedProxy) && proxiedIp != null && proxiedIp.matches("[0-9A-Fa-f:.]{1,45}")) ip = proxiedIp;

        if (path.startsWith("/api/") && request.getMethod() != HttpMethod.OPTIONS) {
            boolean form = request.getMethod() == HttpMethod.POST && AUTH_FORMS.contains(path);
            String key = (form ? "identity:" : "api:") + ip;
            int capacity = form ? 15 : 240;
            if (!clients.get(key, ignored -> new Budget(capacity)).allow()) {
                exchange.getResponse().getHeaders().set("Retry-After", form ? "4" : "1");
                return problem(exchange, HttpStatus.TOO_MANY_REQUESTS, "Trop de requêtes. Réessayez dans quelques secondes.");
            }
        }
        String auditIp = ip;
        var forwarded = request.mutate().headers(headers -> {
            headers.remove("X-Medilink-Client-IP");
            headers.remove("Forwarded");
            headers.remove("X-Forwarded-For");
            headers.set("X-Medilink-Audit-IP", auditIp);
            headers.set(CORRELATION, correlation);
        }).build();
        long started = System.nanoTime();
        return chain.filter(exchange.mutate().request(forwarded).build()).doFinally(signal -> {
            var status = exchange.getResponse().getStatusCode();
            LoggerFactory.getLogger(GatewayTraffic.class).info("request correlationId={} method={} status={} durationMs={}",
                    correlation, request.getMethod(), status == null ? "unknown" : status.value(),
                    (System.nanoTime() - started) / 1_000_000);
        });
    }

    static Mono<Void> problem(ServerWebExchange exchange, HttpStatus status, String message) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String json = "{\"status\":" + status.value() + ",\"detail\":\"" + message + "\",\"correlationId\":\""
                + response.getHeaders().getFirst(CORRELATION) + "\"}";
        return response.writeWith(Mono.just(response.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8))));
    }

    static final class Budget {
        private final int capacity;
        private double tokens;
        private long previous = System.nanoTime();

        Budget(int capacity) {
            this.capacity = capacity;
            this.tokens = capacity;
        }

        synchronized boolean allow() {
            long now = System.nanoTime();
            tokens = Math.min(capacity, tokens + (now - previous) * capacity / 60_000_000_000.0);
            previous = now;
            if (tokens < 1) return false;
            tokens--;
            return true;
        }
    }
}
