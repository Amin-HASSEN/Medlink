package fr.medilink.gateway;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
class GatewayFallback {
    @RequestMapping("/gateway-unavailable")
    Mono<Void> unavailable(ServerWebExchange exchange) {
        return GatewayTraffic.problem(exchange, HttpStatus.SERVICE_UNAVAILABLE, "Ce service est temporairement indisponible.");
    }
}
