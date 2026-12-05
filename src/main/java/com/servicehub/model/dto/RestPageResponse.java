package com.servicehub.model.dto;

import java.util.List;
import org.springframework.data.domain.Page;

public record RestPageResponse<T>(List<T> content, PageMetadata page) {
    public record PageMetadata(int size, int number, long totalElements, int totalPages) { }

    public static <T> RestPageResponse<T> from(Page<T> page) {
        return new RestPageResponse<>(page.getContent(),
                new PageMetadata(page.getSize(), page.getNumber(), page.getTotalElements(), page.getTotalPages()));
    }

    public static <T> RestPageResponse<T> from(PageResponse<T> page) {
        return new RestPageResponse<>(page.content(),
                new PageMetadata(page.size(), page.page(), page.totalElements(), page.totalPages()));
    }
}
