package com.smarthire.backend.shared.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Stable flat pagination envelope matching frontend {@code PageResponse<T>}.
 * Avoids Spring Data 4.x {@code VIA_DTO} nested {@code page} wrapper breaking callers expecting top-level page fields.
 */
public record PageResponse<T>(
        List<T> content,
        int totalPages,
        long totalElements,
        int number,
        int size,
        boolean first,
        boolean last,
        boolean empty
) {
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getTotalPages(),
                page.getTotalElements(),
                page.getNumber(),
                page.getSize(),
                page.isFirst(),
                page.isLast(),
                page.isEmpty()
        );
    }
}
