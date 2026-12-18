package com.scaleurl.dto.response;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Envelope for every error: {@code {success:false, message, errorCode, timestamp}}. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorResponse(boolean success, String message, String errorCode, Instant timestamp, String path,
                            List<FieldError> fieldErrors) {

    public record FieldError(String field, String message) {
    }

    public static ErrorResponse of(String errorCode, String message, String path) {
        return new ErrorResponse(false, message, errorCode, Instant.now(), path, List.of());
    }

    public static ErrorResponse withFields(String errorCode, String message, String path, List<FieldError> fields) {
        return new ErrorResponse(false, message, errorCode, Instant.now(), path, fields);
    }
}
