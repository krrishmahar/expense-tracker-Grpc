package com.krrish.expensetracker.api_gateway.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.api_gateway.ratelimit.GatewayRateLimitProperties;
import com.krrish.expensetracker.api_gateway.ratelimit.GatewayRateLimitWebFilter;
import com.krrish.expensetracker.api_gateway.ratelimit.RedisTokenBucketRateLimiter;
import com.krrish.expensetracker.api_gateway.security.JwtAuthenticationWebFilter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import reactor.core.publisher.Mono;

/**
 * Stateless WebFlux security configuration validating JWTs on protected gateway routes.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    private final JwtAuthenticationWebFilter jwtAuthenticationWebFilter;
    private final ObjectProvider<RedisTokenBucketRateLimiter> tokenBucketRateLimiterProvider;
    private final KeyResolver ipKeyResolver;
    private final KeyResolver userOrIpKeyResolver;
    private final GatewayRateLimitProperties rateLimitProperties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<MeterRegistry> meterRegistryProvider;

    @Value("${springdoc.swagger-ui.enabled:true}")
    private boolean swaggerEnabled;

    public SecurityConfig(
            JwtAuthenticationWebFilter jwtAuthenticationWebFilter,
            ObjectProvider<RedisTokenBucketRateLimiter> tokenBucketRateLimiterProvider,
            @Qualifier("ipKeyResolver") KeyResolver ipKeyResolver,
            @Qualifier("userOrIpKeyResolver") KeyResolver userOrIpKeyResolver,
            GatewayRateLimitProperties rateLimitProperties,
            ObjectMapper objectMapper,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.jwtAuthenticationWebFilter = jwtAuthenticationWebFilter;
        this.tokenBucketRateLimiterProvider = tokenBucketRateLimiterProvider;
        this.ipKeyResolver = ipKeyResolver;
        this.userOrIpKeyResolver = userOrIpKeyResolver;
        this.rateLimitProperties = rateLimitProperties;
        this.objectMapper = objectMapper;
        this.meterRegistryProvider = meterRegistryProvider;
    }

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        GatewayRateLimitWebFilter rateLimitWebFilter = new GatewayRateLimitWebFilter(
                tokenBucketRateLimiterProvider.getIfAvailable(),
                ipKeyResolver,
                userOrIpKeyResolver,
                rateLimitProperties,
                objectMapper,
                meterRegistryProvider.getIfAvailable()
        );

        return http
                // Stateless Bearer-JWT REST API (no session cookies); CSRF does not apply.
                .csrf(ServerHttpSecurity.CsrfSpec::disable) // NOSONAR java:S4502
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((exchange, ex) -> {
                            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                            return Mono.empty();
                        })
                )
                .authorizeExchange(exchanges -> {
                    exchanges.pathMatchers(
                            "/api/v1/auth/register",
                            "/api/v1/auth/login",
                            "/actuator/health",
                            "/actuator/health/**",
                            "/actuator/info"
                    ).permitAll();

                    if (swaggerEnabled) {
                        exchanges.pathMatchers(
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/webjars/**"
                        ).permitAll();
                    }

                    exchanges.anyExchange().authenticated();
                })
                .addFilterAt(jwtAuthenticationWebFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .addFilterAfter(rateLimitWebFilter, SecurityWebFiltersOrder.AUTHORIZATION)
                .build();
    }
}
