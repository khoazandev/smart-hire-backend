package com.smarthire.backend.features.auth.service;

import com.smarthire.backend.features.auth.dto.AdminUserResponse;
import com.smarthire.backend.features.auth.dto.UpdateUserRoleRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AdminUserService {

    Page<AdminUserResponse> listUsers(String keyword, String role, Boolean active, Pageable pageable);

    AdminUserResponse getUserById(Long id);

    AdminUserResponse toggleActive(Long id);

    AdminUserResponse updateRole(Long id, UpdateUserRoleRequest request);
}
