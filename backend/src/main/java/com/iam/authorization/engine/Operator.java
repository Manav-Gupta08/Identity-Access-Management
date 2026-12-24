package com.iam.authorization.engine;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

/** Comparisons an access policy condition can make. A missing attribute never matches a positive comparison. */
public enum Operator {
    EQUALS {
        @Override
        boolean test(Object actual, Object expected) {
            return same(actual, expected);
        }
    },
    NOT_EQUALS {
        @Override
        boolean test(Object actual, Object expected) {
            return !same(actual, expected);
        }
    },
    IN {
        @Override
        boolean test(Object actual, Object expected) {
            return ((List<?>) expected).stream().anyMatch(item -> same(actual, item));
        }

        @Override
        String rejects(Object expected) {
            return requireList(expected);
        }
    },
    NOT_IN {
        @Override
        boolean test(Object actual, Object expected) {
            return !IN.test(actual, expected);
        }

        @Override
        String rejects(Object expected) {
            return requireList(expected);
        }
    },
    CONTAINS {
        @Override
        boolean test(Object actual, Object expected) {
            return actual instanceof Collection<?> items
                    ? items.stream().anyMatch(item -> same(item, expected))
                    : actual != null && text(actual).contains(text(expected));
        }
    },
    STARTS_WITH {
        @Override
        boolean test(Object actual, Object expected) {
            return actual != null && text(actual).startsWith(text(expected));
        }
    },
    AT_LEAST {
        @Override
        boolean test(Object actual, Object expected) {
            return actual instanceof Number a && a.doubleValue() >= ((Number) expected).doubleValue();
        }

        @Override
        String rejects(Object expected) {
            return expected instanceof Number ? null : "needs a number";
        }
    },
    AT_MOST {
        @Override
        boolean test(Object actual, Object expected) {
            return actual instanceof Number a && a.doubleValue() <= ((Number) expected).doubleValue();
        }

        @Override
        String rejects(Object expected) {
            return expected instanceof Number ? null : "needs a number";
        }
    },
    IP_IN_RANGE {
        @Override
        boolean test(Object actual, Object expected) {
            return actual != null
                    && ranges(expected).stream()
                            .anyMatch(range -> new IpAddressMatcher(text(range)).matches(actual.toString()));
        }

        @Override
        String rejects(Object expected) {
            try {
                ranges(expected).forEach(range -> new IpAddressMatcher(text(range)));
                return ranges(expected).isEmpty() ? "needs at least one range" : null;
            } catch (IllegalArgumentException ex) {
                return "needs addresses or CIDR ranges such as 10.0.0.0/8";
            }
        }

        private List<?> ranges(Object expected) {
            return expected instanceof List<?> list ? list : List.of(expected);
        }
    },
    /** Inclusive start, exclusive end, in UTC. A window such as 22:00 to 06:00 wraps past midnight. */
    TIME_BETWEEN {
        @Override
        boolean test(Object actual, Object expected) {
            if (actual == null) {
                return false;
            }
            LocalTime time = LocalTime.parse(actual.toString());
            LocalTime from = LocalTime.parse(((List<?>) expected).get(0).toString());
            LocalTime to = LocalTime.parse(((List<?>) expected).get(1).toString());
            boolean afterStart = !time.isBefore(from);
            boolean beforeEnd = time.isBefore(to);
            return from.isBefore(to) ? afterStart && beforeEnd : afterStart || beforeEnd;
        }

        @Override
        String rejects(Object expected) {
            try {
                if (expected instanceof List<?> list && list.size() == 2) {
                    list.forEach(item -> LocalTime.parse(item.toString()));
                    return null;
                }
            } catch (DateTimeParseException ex) {
                // Falls through to the shared explanation.
            }
            return "needs a start and an end such as [\"09:00\", \"17:00\"]";
        }
    };

    abstract boolean test(Object actual, Object expected);

    /** Returns why an operand cannot be used, or null when it is fine. */
    String rejects(Object expected) {
        return expected == null || expected instanceof Collection<?> ? "needs a single value" : null;
    }

    private static String requireList(Object expected) {
        return expected instanceof List<?> list && !list.isEmpty() ? null : "needs a non-empty list";
    }

    private static boolean same(Object left, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue()) == 0;
        }
        return left != null && right != null && Objects.equals(text(left), text(right));
    }

    private static String text(Object value) {
        return value.toString().toLowerCase(Locale.ROOT);
    }
}
