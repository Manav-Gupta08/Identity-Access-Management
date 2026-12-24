package com.iam.common.persistence;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Converts between Java collections and PostgreSQL {@code text[]} columns. */
public final class PgArrays {

    private PgArrays() {}

    public static List<String> strings(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }

    public static Set<String> stringSet(ResultSet rs, String column) throws SQLException {
        return new LinkedHashSet<>(strings(rs, column));
    }

    /** For binding: the driver maps {@code String[]} to {@code text[]}. */
    public static String[] of(Collection<String> values) {
        return values.toArray(String[]::new);
    }

    public static String[] ofEnums(Collection<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).toArray(String[]::new);
    }
}
