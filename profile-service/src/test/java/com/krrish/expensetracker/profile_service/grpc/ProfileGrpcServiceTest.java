package com.krrish.expensetracker.profile_service.grpc;

import com.krrish.expensetracker.profile.LoginRequest;
import com.krrish.expensetracker.profile.ProfileRequest;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import com.krrish.expensetracker.profile.RegisterRequest;
import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import com.krrish.expensetracker.profile_service.exception.ProfileGrpcExceptionHandler;
import com.krrish.expensetracker.profile_service.repository.ProfileRepository;
import com.krrish.expensetracker.profile_service.security.JwtService;
import com.krrish.expensetracker.profile_service.service.ProfileMapper;
import com.krrish.expensetracker.profile_service.service.ProfileService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.grpc.server.exception.GrpcExceptionHandlerInterceptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProfileGrpcServiceTest {

    @Mock
    private ProfileRepository profileRepository;

    private Server server;
    private ManagedChannel channel;
    private ProfileServiceGrpc.ProfileServiceBlockingStub stub;

    @BeforeEach
    void setUp() throws Exception {
        JwtProperties props = new JwtProperties();
        props.setSecret("test-jwt-secret-key-at-least-32-bytes-long");
        props.setExpirationMs(60_000L);

        ProfileService service = new ProfileService(profileRepository, new BCryptPasswordEncoder(), new JwtService(props));
        ProfileGrpcService grpcService = new ProfileGrpcService(service, new ProfileMapper());

        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(grpcService)
                .intercept(new GrpcExceptionHandlerInterceptor(new ProfileGrpcExceptionHandler()))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        stub = ProfileServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void registerLoginAndGetProfileOverGrpc() {
        UUID id = UUID.randomUUID();
        when(profileRepository.existsByEmailIgnoreCase("bob@example.com")).thenReturn(false);
        when(profileRepository.save(any(ProfileEntity.class))).thenAnswer(inv -> {
            ProfileEntity e = inv.getArgument(0);
            e.setId(id);
            e.setCreatedAt(Instant.now());
            return e;
        });

        var reg = stub.register(RegisterRequest.newBuilder()
                .setFullName("Bob")
                .setEmail("bob@example.com")
                .setPassword("secret123")
                .build());
        assertThat(reg.getProfile().getProfileId()).isEqualTo(id.toString());
        assertThat(reg.getToken().getToken()).isNotBlank();

        ProfileEntity stored = ProfileEntity.builder()
                .id(id)
                .fullName("Bob")
                .email("bob@example.com")
                .passwordHash(new BCryptPasswordEncoder().encode("secret123"))
                .createdAt(Instant.now())
                .isActive(true)
                .build();
        when(profileRepository.findByEmailIgnoreCase("bob@example.com")).thenReturn(Optional.of(stored));

        var login = stub.login(LoginRequest.newBuilder()
                .setEmail("bob@example.com")
                .setPassword("secret123")
                .build());
        assertThat(login.getTokenInfo().getToken()).isNotBlank();

        var fetched = stub.getProfile(ProfileRequest.newBuilder().setEmail("bob@example.com").build());
        assertThat(fetched.getProfile().getFullName()).isEqualTo("Bob");
    }

    @Test
    void missingProfileMapsToGrpcNotFound() {
        when(profileRepository.findByEmailIgnoreCase("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> stub.getProfile(ProfileRequest.newBuilder().setEmail("nobody@example.com").build()))
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.NOT_FOUND);
    }
}
