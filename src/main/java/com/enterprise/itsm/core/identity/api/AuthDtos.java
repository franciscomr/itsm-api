package com.enterprise.itsm.core.identity.api;

import com.enterprise.itsm.core.identity.application.AuthModels.EmployeeView;
import com.enterprise.itsm.core.identity.application.AuthModels.LoginResult;
import com.enterprise.itsm.core.identity.application.AuthModels.MeResult;
import com.enterprise.itsm.core.identity.application.AuthModels.PermissionView;
import com.enterprise.itsm.core.identity.application.AuthModels.RoleAssignmentView;
import com.enterprise.itsm.core.identity.application.AuthModels.ScopeView;
import com.enterprise.itsm.core.identity.application.AuthModels.UserView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 180) String email,
            @NotEmpty String password
    ) {
    }

    public record RoleAssignmentResponse(
            UUID roleId,
            String roleCode,
            String scopeType,
            UUID scopeLocationId
    ) {
        static RoleAssignmentResponse from(RoleAssignmentView view) {
            return new RoleAssignmentResponse(
                    view.roleId(), view.roleCode(), view.scopeType(), view.scopeLocationId());
        }
    }

    public record UserResponse(
            UUID id,
            UUID employeeId,
            String email,
            boolean active,
            Instant createdAt,
            Instant updatedAt,
            UUID createdBy,
            UUID updatedBy,
            List<RoleAssignmentResponse> roles
    ) {
        static UserResponse from(UserView view) {
            return new UserResponse(
                    view.id(),
                    view.employeeId(),
                    view.email(),
                    view.active(),
                    view.createdAt(),
                    view.updatedAt(),
                    view.createdBy(),
                    view.updatedBy(),
                    view.roles().stream().map(RoleAssignmentResponse::from).toList()
            );
        }
    }

    public record EmployeeResponse(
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
        static EmployeeResponse from(EmployeeView view) {
            return view == null ? null : new EmployeeResponse(
                    view.id(),
                    view.employeeNumber(),
                    view.firstName(),
                    view.lastName(),
                    view.email(),
                    view.departmentId(),
                    view.positionId(),
                    view.locationId(),
                    view.active(),
                    view.createdAt(),
                    view.updatedAt(),
                    view.createdBy(),
                    view.updatedBy()
            );
        }
    }

    public record ScopeResponse(
            String scopeType,
            UUID scopeLocationId
    ) {
        static ScopeResponse from(ScopeView view) {
            return new ScopeResponse(view.scopeType(), view.scopeLocationId());
        }
    }

    public record PermissionResponse(
            String code,
            List<ScopeResponse> scopes
    ) {
        static PermissionResponse from(PermissionView view) {
            return new PermissionResponse(
                    view.code(),
                    view.scopes().stream().map(ScopeResponse::from).toList()
            );
        }
    }

    public record LoginResponse(
            String accessToken,
            Instant expiresAt,
            UserResponse user
    ) {
        static LoginResponse from(LoginResult result) {
            return new LoginResponse(
                    result.accessToken(),
                    result.expiresAt(),
                    UserResponse.from(result.user())
            );
        }
    }

    public record MeResponse(
            UserResponse user,
            EmployeeResponse employee,
            List<PermissionResponse> permissions
    ) {
        static MeResponse from(MeResult result) {
            return new MeResponse(
                    UserResponse.from(result.user()),
                    EmployeeResponse.from(result.employee()),
                    result.permissions().stream().map(PermissionResponse::from).toList()
            );
        }
    }
}
