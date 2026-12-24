package com.iam.common.web;

import java.util.List;
import java.util.function.Function;

/**
 * Keyset page for event streams, where counting or skipping rows would get slower as history grows.
 *
 * @param nextCursor pass back to continue, or null at the end
 */
public record CursorPage<T>(List<T> items, String nextCursor) {

    /** @param rows up to {@code limit + 1} rows; the extra one only signals that more exist */
    public static <T> CursorPage<T> of(List<T> rows, int limit, Function<T, String> cursor) {
        if (rows.size() <= limit) {
            return new CursorPage<>(rows, null);
        }
        List<T> items = List.copyOf(rows.subList(0, limit));
        return new CursorPage<>(items, cursor.apply(items.getLast()));
    }
}
