package com.smarthire.backend.features.auth.controller;

import com.smarthire.backend.features.auth.dto.AdminUserResponse;
import com.smarthire.backend.features.auth.dto.UpdateUserRoleRequest;
import com.smarthire.backend.features.auth.service.AdminUserService;
import com.smarthire.backend.shared.constants.ApiPaths;
import com.smarthire.backend.shared.dto.ApiResponse;
import com.smarthire.backend.shared.dto.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(ApiPaths.ADMIN + "/users")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin Users", description = "Admin user management APIs")
public class AdminUserController {

    private final AdminUserService adminUserService;

    @GetMapping
    @Operation(summary = "List users", description = "Paginated user list with optional keyword, role, and active filters")
    public ResponseEntity<ApiResponse<PageResponse<AdminUserResponse>>> listUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean active) {

        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<AdminUserResponse> users = adminUserService.listUsers(keyword, role, active, pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(users)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get user by ID", description = "Returns user details without sensitive fields")
    public ResponseEntity<ApiResponse<AdminUserResponse>> getUserById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(adminUserService.getUserById(id)));
    }

    @PatchMapping("/{id}/toggle-active")
    @Operation(summary = "Toggle user active status", description = "Locks or unlocks a user account; revokes refresh tokens when locking")
    public ResponseEntity<ApiResponse<AdminUserResponse>> toggleActive(@PathVariable Long id) {
        AdminUserResponse updated = adminUserService.toggleActive(id);
        return ResponseEntity.ok(ApiResponse.success("User status updated", updated));
    }

    @PatchMapping("/{id}/role")
    @Operation(summary = "Update user role", description = "Changes a user's role (CANDIDATE, HR, ADMIN)")
    public ResponseEntity<ApiResponse<AdminUserResponse>> updateRole(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserRoleRequest request) {
        AdminUserResponse updated = adminUserService.updateRole(id, request);
        return ResponseEntity.ok(ApiResponse.success("User role updated", updated));
    }
}
