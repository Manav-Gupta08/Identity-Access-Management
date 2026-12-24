package com.iam.common.error;

import java.io.Serial;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An expected failure with a client-safe explanation. */
public class ApiException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    static final String RETRY_AFTER = "retryAfterSeconds";

    private final ErrorCode code;
    private final transient Map<String, Object> properties = new LinkedHashMap<>();

    public ApiException(ErrorCode code) {
        this(code, code.defaultDetail());
    }

    public ApiException(ErrorCode code, String detail) {
        super(detail);
        this.code = code;
    }

    /** @param retryAfterSeconds also sent as the standard {@code Retry-After} header */
    public static ApiException rateLimited(long retryAfterSeconds) {
        return new ApiException(ErrorCode.RATE_LIMITED).with(RETRY_AFTER, retryAfterSeconds);
    }

    public static ApiException notFound(String what) {
        return new ApiException(ErrorCode.NOT_FOUND, what + " does not exist");
    }

    public static ApiException conflict(String detail) {
        return new ApiException(ErrorCode.CONFLICT, detail);
    }

    public static ApiException invalid(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message)
                .with("errors", List.of(new FieldViolation(field, message)));
    }

    public ApiException with(String key, Object value) {
        properties.put(key, value);
        return this;
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, Object> properties() {
        return properties;
    }

    /** One rejected input. */
    public record FieldViolation(String field, String message) {}
}
