package com.reference.rest.infrastructure.adapter.in.web.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Paginated response wrapper")
public record PageResponse<T>(

    @Schema(description = "Page contents")
    List<T> content,

    @Schema(description = "Current page number (0-based)", example = "0")
    int page,

    @Schema(description = "Number of items per page", example = "20")
    int size,

    @Schema(description = "Total number of items across all pages", example = "157")
    long totalElements,

    @Schema(description = "Total number of pages", example = "8")
    int totalPages,

    @Schema(description = "Whether this is the first page", example = "true")
    boolean first,

    @Schema(description = "Whether this is the last page", example = "false")
    boolean last,

    @Schema(description = "Whether the page has content", example = "true")
    boolean hasContent,

    @Schema(description = "Sort information")
    String sort
) {
    public static <E, D> PageResponse<D> from(Page<E> page, Function<E, D> mapper) {
        return new PageResponse<>(
            page.getContent().stream().map(mapper).toList(),
            page.getNumber(),
            page.getSize(),
            page.getTotalElements(),
            page.getTotalPages(),
            page.isFirst(),
            page.isLast(),
            page.hasContent(),
            page.getSort().toString()
        );
    }
}
