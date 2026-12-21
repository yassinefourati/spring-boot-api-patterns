package com.reference.rest.infrastructure.adapter.in.web.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class BulkOperationResponse<T> {
    private int total;
    private int succeeded;
    private int failed;
    private List<T> results;
    private List<BulkError> errors;

    @Data
    @Builder
    public static class BulkError {
        private int index;
        private String field;
        private String message;
    }
}
