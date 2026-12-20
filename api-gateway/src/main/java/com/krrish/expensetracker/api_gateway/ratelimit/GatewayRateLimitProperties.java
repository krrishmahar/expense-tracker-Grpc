package com.krrish.expensetracker.api_gateway.ratelimit;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for distributed gateway rate-limiting policies.
 *
 * <p>Initial defaults target a small production deployment with endpoint-sensitivity tiers:
 * <ul>
 *   <li>{@code auth}: IP-scoped ({@code rl:auth:ip:<ip>}) protecting BCrypt CPU & credential stuffing.</li>
 *   <li>{@code read}: User-scoped ({@code rl:read:user:<principal>}) for high-frequency GET reads.</li>
 *   <li>{@code write}: User-scoped ({@code rl:write:user:<principal>}) for POST/PUT/DELETE mutations.</li>
 *   <li>{@code report}: User-scoped ({@code rl:report:user:<principal>}) for aggregation queries ({@code /balance}).</li>
 * </ul>
 * Legacy {@code api} remains available for backwards compatibility with older configs/tests.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.rate-limit")
public class GatewayRateLimitProperties {

    private boolean enabled = true;
    private boolean failOpen = true;
    private RoutePolicy auth = new RoutePolicy(10, 20);
    private RoutePolicy read = new RoutePolicy(60, 120);
    private RoutePolicy write = new RoutePolicy(25, 50);
    private RoutePolicy report = new RoutePolicy(15, 30);
    private RoutePolicy api = new RoutePolicy(60, 120);

    @Getter
    @Setter
    public static class RoutePolicy {
        private int replenishRate;
        private int burstCapacity;

        public RoutePolicy() {
        }

        public RoutePolicy(int replenishRate, int burstCapacity) {
            this.replenishRate = replenishRate;
            this.burstCapacity = burstCapacity;
        }
    }
}
