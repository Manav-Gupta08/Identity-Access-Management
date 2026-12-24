package com.iam.common.persistence;

/** Builds {@code ILIKE} patterns in which the user's own wildcards are plain characters. */
public final class SearchPattern {

    private SearchPattern() {}

    /** @return null for blank input, so a query can skip the condition */
    public static String containing(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }
        String escaped = search.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
