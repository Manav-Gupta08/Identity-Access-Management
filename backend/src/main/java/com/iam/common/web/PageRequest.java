package com.iam.common.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Offset paging for directories small enough to count. */
public record PageRequest(
        @Min(0) @Max(10_000) Integer page, @Min(1) @Max(100) Integer size) {

    private static final int DEFAULT_SIZE = 25;

    public PageRequest {
        page = page == null ? 0 : page;
        size = size == null ? DEFAULT_SIZE : size;
    }

    public int offset() {
        return page * size;
    }
}
