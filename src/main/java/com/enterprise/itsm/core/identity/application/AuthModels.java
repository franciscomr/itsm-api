package com.enterprise.itsm.core.identity.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthModels {

    private AuthModels() {
    }

    public record RoleAssignmentView(
            UUID roleId,
            String roleCode,
            String scopeType,
            UUID scopeLocationId
    ) {
    }

    public record UserView(
            UUID id,
            UUID employeeId,
            String email,
            boolean active,
            Instant createdAt,
            Instant updatedAt,
            UUID createdBy,
            UUID updatedBy,
            List<RoleAssignmentView> roles
    ) {
    }

    public record EmployeeView(
            UUID id,
            String employeeNumber,
            String firstName,
            String lastName,
            String email,
            UUID departmentId,
            UUID positionId,
            UUID locationId,
            boolean active,
            Instant createdAt,
            Instant updatedAt,
            UUID createdBy,
            UUID updatedBy
    ) {
    }

    public record ScopeView(
            String scopeType,
            UUID scopeLocationId
    ) {
    }

    public record PermissionView(
            String code,
            List<ScopeView> scopes
    ) {
    }

    public record LoginResult(
            String accessToken,
            Instant expiresAt,
            UserView user
    ) {
    }

    public record MeResult(
            UserView user,
            EmployeeView employee,
            List<PermissionView> permissions
    ) {
    }

    public sealed interface LoginOutcome permits LoginSucceeded, LoginInvalidCredentials, LoginRateLimited {
    }

    public record LoginSucceeded(String accessToken, Instant expiresAt, UserView user) implements LoginOutcome {
    }

    public record LoginInvalidCredentials(UUID userId, String reason) implements LoginOutcome {
    }

    public record LoginRateLimited(UUID userId, String reason) implements LoginOutcome {
    }
}
