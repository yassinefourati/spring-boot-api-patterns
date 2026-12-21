package com.reference.graphql.application;

import org.springframework.data.domain.Page;

import java.util.List;

/** Matches the *Page and PageInfo types in the schema. */
public record PageResult<T>(List<T> content, PageInfo pageInfo) {
    public record PageInfo(int page, int size, long totalElements, int totalPages, boolean hasNext) {}

    public static <T> PageResult<T> of(Page<T> page) {
        return new PageResult<>(page.getContent(),
            new PageInfo(page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages(), page.hasNext()));
    }
}
