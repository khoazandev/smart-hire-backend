package com.smarthire.backend.features.auth.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ResourceNotFoundException;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.auth.dto.AdminUserResponse;
import com.smarthire.backend.features.auth.dto.UpdateUserRoleRequest;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.RefreshTokenRepository;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.shared.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminUserServiceImpl implements AdminUserService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<AdminUserResponse> listUsers(String keyword, String role, Boolean active, Pageable pageable) {
        String keywordPattern = (keyword != null && !keyword.isBlank())
                ? "%" + keyword.trim().toLowerCase() + "%"
                : null;
        Role roleEnum = (role != null && !role.isBlank()) ? parseRole(role) : null;

        return userRepository.searchAdminUsers(keywordPattern, roleEnum, active, pageable)
                .map(this::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminUserResponse getUserById(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        return toResponse(user);
    }

    @Override
    @Transactional
    public AdminUserResponse toggleActive(Long id) {
        Long currentUserId = SecurityUtils.getCurrentUserId();
        if (id.equals(currentUserId)) {
            throw new BadRequestException("Admin cannot deactivate their own account");
        }

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        boolean newActive = !Boolean.TRUE.equals(user.getIsActive());
        user.setIsActive(newActive);
        User saved = userRepository.save(user);

        if (!newActive) {
            refreshTokenRepository.revokeAllByUserId(saved.getId());
            log.info("Admin {} deactivated user {} and revoked all refresh tokens", currentUserId, saved.getId());
        } else {
            log.info("Admin {} reactivated user {}", currentUserId, saved.getId());
        }

        return toResponse(saved);
    }

    @Override
    @Transactional
    public AdminUserResponse updateRole(Long id, UpdateUserRoleRequest request) {
        Role newRole = parseRole(request.getRole());
        Long currentUserId = SecurityUtils.getCurrentUserId();
        if (id.equals(currentUserId) && newRole != Role.ADMIN) {
            throw new BadRequestException("Admin cannot demote their own role");
        }

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        user.setRole(newRole);
        User saved = userRepository.save(user);
        log.info("Admin {} updated role of user {} to {}", currentUserId, saved.getId(), newRole);
        return toResponse(saved);
    }

    private Role parseRole(String role) {
        try {
            return Role.valueOf(role.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid role. Must be CANDIDATE, HR, or ADMIN");
        }
    }

    private AdminUserResponse toResponse(User user) {
        return AdminUserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .phone(user.getPhone())
                .avatarUrl(user.getAvatarUrl())
                .role(user.getRole() != null ? user.getRole().name() : null)
                .active(Boolean.TRUE.equals(user.getIsActive()))
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }
}
