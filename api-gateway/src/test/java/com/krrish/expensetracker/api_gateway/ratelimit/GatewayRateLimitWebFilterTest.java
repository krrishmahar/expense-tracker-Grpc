package com.krrish.expensetracker.api_gateway.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GatewayRateLimitWebFilterTest {

    @Test
    void classifiesEndpointsIntoDistinctSensitivityPolicies() {
        GatewayRateLimitProperties props = new GatewayRateLimitProperties();
        GatewayRateLimitWebFilter filter = new GatewayRateLimitWebFilter(
                mock(RedisTokenBucketRateLimiter.class),
                exchange -> Mono.just("ip:1.2.3.4"),
                exchange -> Mono.just("user:alice@example.com"),
                props,
                new ObjectMapper(),
                new SimpleMeterRegistry()
        );

        assertThat(filter.classify("/api/v1/auth/login", HttpMethod.POST).name()).isEqualTo("auth");
        assertThat(filter.classify("/api/v1/auth/login", HttpMethod.POST).ipScoped()).isTrue();
        assertThat(filter.classify("/api/v1/balance", HttpMethod.GET).name()).isEqualTo("report");
        assertThat(filter.classify("/api/v1/transactions", HttpMethod.GET).name()).isEqualTo("read");
        assertThat(filter.classify("/api/v1/categories", HttpMethod.GET).name()).isEqualTo("read");
        assertThat(filter.classify("/api/v1/transactions", HttpMethod.POST).name()).isEqualTo("write");
        assertThat(filter.classify("/api/v1/income", HttpMethod.PUT).name()).isEqualTo("write");
    }

    @Test
    void returnsExactRetryAfterHeaderAndRecordsLowCardinalityMetrics() {
        RedisTokenBucketRateLimiter limiter = mock(RedisTokenBucketRateLimiter.class);
        when(limiter.allowRequest(anyString(), anyDouble(), anyDouble()))
                .thenReturn(Mono.just(new RedisTokenBucketRateLimiter.Decision(false, 0, 2_350)));

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GatewayRateLimitWebFilter filter = new GatewayRateLimitWebFilter(
                limiter,
                exchange -> Mono.just("ip:1.2.3.4"),
                exchange -> Mono.just("user:alice@example.com"),
                new GatewayRateLimitProperties(),
                new ObjectMapper(),
                registry
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/balance").build()
        );
        WebFilterChain chain = ex -> Mono.empty();

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("3");
        assertThat(exchange.getResponse().getHeaders().getFirst(GatewayRateLimitWebFilter.POLICY_HEADER)).isEqualTo("report");
        assertThat(registry.counter("gateway.ratelimit.decisions", "policy", "report", "outcome", "rejected").count())
                .isEqualTo(1.0);
        assertThat(registry.timer("gateway.ratelimit.redis.latency", "policy", "report").count())
                .isEqualTo(1L);
    }
}
