package com.reference.graphql.api;

import com.reference.graphql.domain.BusinessRuleException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

final class PageArgs {
    static final int MAX_SIZE = 100;
    private PageArgs() {}

    static PageRequest of(Integer page, Integer size, Sort sort) {
        int p = page == null ? 0 : page;
        int s = size == null ? 20 : size;
        if (p < 0) throw new BusinessRuleException("INVALID_PAGE", "page must be >= 0");
        if (s < 1 || s > MAX_SIZE) throw new BusinessRuleException("INVALID_PAGE", "size must be between 1 and " + MAX_SIZE);
        return PageRequest.of(p, s, sort);
    }
}
