package com.krrish.expensetracker.api_gateway.ratelimit;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for distributed gateway rate limiting policies.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.rate-limit")
public class GatewayRateLimitProperties {

    private boolean enabled = true;
    private boolean failOpen = true;
    private RoutePolicy auth = new RoutePolicy(5, 10);
    private RoutePolicy api = new RoutePolicy(20, 40);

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
