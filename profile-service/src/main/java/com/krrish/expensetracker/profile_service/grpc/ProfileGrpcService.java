package com.krrish.expensetracker.profile_service.grpc;

import com.krrish.expensetracker.profile.LoginRequest;
import com.krrish.expensetracker.profile.LoginResponse;
import com.krrish.expensetracker.profile.ProfileRequest;
import com.krrish.expensetracker.profile.ProfileResponse;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import com.krrish.expensetracker.profile.RegisterRequest;
import com.krrish.expensetracker.profile.RegisterResponse;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import com.krrish.expensetracker.profile_service.security.JwtService.TokenDetails;
import com.krrish.expensetracker.profile_service.service.ProfileMapper;
import com.krrish.expensetracker.profile_service.service.ProfileService;
import com.krrish.expensetracker.profile_service.service.ProfileService.AuthResult;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import org.springframework.grpc.server.service.GrpcService;

/**
 * gRPC server implementation of {@link ProfileServiceGrpc.ProfileServiceImplBase}.
 */
@GrpcService
@RequiredArgsConstructor
public class ProfileGrpcService extends ProfileServiceGrpc.ProfileServiceImplBase {

    private final ProfileService profileService;
    private final ProfileMapper profileMapper;

    @Override
    public void register(RegisterRequest request, StreamObserver<RegisterResponse> responseObserver) {
        AuthResult result = profileService.register(
                request.getFullName(),
                request.getEmail(),
                request.getPassword()
        );
        RegisterResponse response = RegisterResponse.newBuilder()
                .setToken(profileMapper.toProto(result.tokenDetails()))
                .setProfile(profileMapper.toProto(result.profile()))
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void login(LoginRequest request, StreamObserver<LoginResponse> responseObserver) {
        TokenDetails token = profileService.login(request.getEmail(), request.getPassword());
        LoginResponse response = LoginResponse.newBuilder()
                .setTokenInfo(profileMapper.toProto(token))
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void getProfile(ProfileRequest request, StreamObserver<ProfileResponse> responseObserver) {
        ProfileEntity profile = profileService.getProfileByEmail(request.getEmail());
        ProfileResponse response = ProfileResponse.newBuilder()
                .setProfile(profileMapper.toProto(profile))
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
