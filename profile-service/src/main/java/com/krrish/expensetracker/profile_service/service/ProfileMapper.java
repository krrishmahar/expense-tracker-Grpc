package com.krrish.expensetracker.profile_service.service;

import com.google.protobuf.Timestamp;
import com.krrish.expensetracker.profile.Profile;
import com.krrish.expensetracker.profile.TokenInfo;
import com.krrish.expensetracker.profile_service.dto.AuthHttpResponse;
import com.krrish.expensetracker.profile_service.dto.ProfileHttpResponse;
import com.krrish.expensetracker.profile_service.dto.TokenHttpResponse;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import com.krrish.expensetracker.profile_service.security.JwtService.TokenDetails;
import com.krrish.expensetracker.profile_service.service.ProfileService.AuthResult;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Maps domain entities and JWT details to Protobuf messages and HTTP response DTOs.
 */
@Component
public class ProfileMapper {

    public Profile toProto(ProfileEntity entity) {
        Profile.Builder builder = Profile.newBuilder()
                .setProfileId(entity.getId().toString())
                .setFullName(entity.getFullName())
                .setEmail(entity.getEmail())
                .setProfileImageUrl(entity.getProfileImageUrl() != null ? entity.getProfileImageUrl() : "")
                .setIsActive(entity.isActive());

        if (entity.getCreatedAt() != null) {
            builder.setCreatedAt(toTimestamp(entity.getCreatedAt()));
        }
        if (entity.getDeletedAt() != null) {
            builder.setDeletedAt(toTimestamp(entity.getDeletedAt()));
        }
        return builder.build();
    }

    public TokenInfo toProto(TokenDetails tokenDetails) {
        return TokenInfo.newBuilder()
                .setToken(tokenDetails.token())
                .setIssuedAt(toTimestamp(tokenDetails.issuedAt()))
                .setExpiredAt(toTimestamp(tokenDetails.expiredAt()))
                .build();
    }

    public ProfileHttpResponse toHttp(ProfileEntity entity) {
        return new ProfileHttpResponse(
                entity.getId().toString(),
                entity.getFullName(),
                entity.getEmail(),
                entity.getProfileImageUrl(),
                entity.getCreatedAt(),
                entity.getDeletedAt(),
                entity.isActive()
        );
    }

    public TokenHttpResponse toHttp(TokenDetails tokenDetails) {
        return new TokenHttpResponse(
                tokenDetails.token(),
                tokenDetails.issuedAt(),
                tokenDetails.expiredAt()
        );
    }

    public AuthHttpResponse toHttp(AuthResult authResult) {
        return new AuthHttpResponse(
                toHttp(authResult.tokenDetails()),
                toHttp(authResult.profile())
        );
    }

    private static Timestamp toTimestamp(Instant instant) {
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }
}
