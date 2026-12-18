package com.krrish.expensetracker.api_gateway.grpc;

import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import io.grpc.ManagedChannel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Resolves gRPC client stubs using Eureka discovery metadata (grpc-port) with static channel fallback.
 */
@Component
@RequiredArgsConstructor
public class GrpcStubResolver implements DisposableBean {

    private static final String PROFILE_SERVICE_ID = "PROFILE-SERVICE";
    private static final String EXPENSE_SERVICE_ID = "EXPENSE-SERVICE";
    private static final String PROFILE_FALLBACK_CHANNEL = "profile-service";
    private static final String EXPENSE_FALLBACK_CHANNEL = "expense-service";
    private static final long DEFAULT_DEADLINE_SECONDS = 5L;

    private final GrpcChannelFactory channelFactory;
    private final ObjectProvider<DiscoveryClient> discoveryClientProvider;
    private final Map<String, ManagedChannel> channelCache = new ConcurrentHashMap<>();
    private final AtomicInteger roundRobinCounter = new AtomicInteger();

    public ProfileServiceGrpc.ProfileServiceBlockingStub profileStub() {
        ManagedChannel channel = resolveChannel(PROFILE_SERVICE_ID, PROFILE_FALLBACK_CHANNEL, 9091);
        return ProfileServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(DEFAULT_DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    public ExpenseServiceGrpc.ExpenseServiceBlockingStub expenseStub() {
        ManagedChannel channel = resolveChannel(EXPENSE_SERVICE_ID, EXPENSE_FALLBACK_CHANNEL, 9092);
        return ExpenseServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(DEFAULT_DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    private ManagedChannel resolveChannel(String eurekaServiceId, String fallbackTarget, int defaultGrpcPort) {
        String target = resolveTarget(eurekaServiceId, fallbackTarget, defaultGrpcPort);
        return channelCache.compute(target, (key, existing) -> {
            if (existing != null && !existing.isShutdown() && !existing.isTerminated()) {
                return existing;
            }
            return channelFactory.createChannel(key);
        });
    }

    private String resolveTarget(String eurekaServiceId, String fallbackTarget, int defaultGrpcPort) {
        DiscoveryClient discoveryClient = discoveryClientProvider.getIfAvailable();
        if (discoveryClient == null) {
            return fallbackTarget;
        }
        List<ServiceInstance> instances = discoveryClient.getInstances(eurekaServiceId);
        if (instances == null || instances.isEmpty()) {
            return fallbackTarget;
        }
        int index = Math.floorMod(roundRobinCounter.getAndIncrement(), instances.size());
        ServiceInstance selected = instances.get(index);
        String grpcPort = selected.getMetadata().getOrDefault("grpc-port", String.valueOf(defaultGrpcPort));
        return "static://" + selected.getHost() + ":" + grpcPort;
    }

    @Override
    public void destroy() {
        channelCache.values().forEach(ManagedChannel::shutdown);
        for (ManagedChannel channel : channelCache.values()) {
            try {
                if (!channel.awaitTermination(DEFAULT_DEADLINE_SECONDS, TimeUnit.SECONDS)) {
                    channel.shutdownNow();
                }
            } catch (InterruptedException ex) {
                channel.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        channelCache.clear();
    }
}
