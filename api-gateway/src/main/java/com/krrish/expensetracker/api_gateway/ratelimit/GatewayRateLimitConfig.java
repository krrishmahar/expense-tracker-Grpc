package com.krrish.expensetracker.api_gateway.ratelimit;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.Principal;

/**
 * Configures Spring Cloud Gateway {@link KeyResolver}s and per-route {@link RedisRateLimiter} policies.
 */
@Configuration
public class GatewayRateLimitConfig {

    public static final String AUTH_ROUTE_ID = "auth-route";
    public static final String API_ROUTE_ID = "api-route";

    public GatewayRateLimitConfig(
            ObjectProvider<RedisRateLimiter> redisRateLimiterProvider,
            GatewayRateLimitProperties properties
    ) {
        RedisRateLimiter limiter = redisRateLimiterProvider.getIfAvailable();
        if (limiter != null) {
            limiter.getConfig().put(AUTH_ROUTE_ID, new RedisRateLimiter.Config()
                    .setReplenishRate(properties.getAuth().getReplenishRate())
                    .setBurstCapacity(properties.getAuth().getBurstCapacity())
                    .setRequestedTokens(1));
            limiter.getConfig().put(API_ROUTE_ID, new RedisRateLimiter.Config()
                    .setReplenishRate(properties.getApi().getReplenishRate())
                    .setBurstCapacity(properties.getApi().getBurstCapacity())
                    .setRequestedTokens(1));
        }
    }

    @Bean("ipKeyResolver")
    public KeyResolver ipKeyResolver() {
        return exchange -> Mono.just("ip:" + extractClientIp(exchange));
    }

    @Bean("userOrIpKeyResolver")
    @Primary
    public KeyResolver userOrIpKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .map(Principal::getName)
                .filter(name -> !name.isBlank())
                .map(name -> "user:" + name)
                .switchIfEmpty(Mono.fromSupplier(() -> "ip:" + extractClientIp(exchange)));
    }

    static String extractClientIp(ServerWebExchange exchange) {
        String forwardedFor = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            String firstHop = forwardedFor.split(",")[0].trim();
            if (!firstHop.isBlank()) {
                return firstHop;
            }
        }
        InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
        if (remoteAddress == null) {
            return "unknown";
        }
        InetAddress address = remoteAddress.getAddress();
        return address != null ? address.getHostAddress() : remoteAddress.getHostString();
    }
}
