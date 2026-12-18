package com.scaleurl.exception;

/**
 * Base class for expected, client-facing failures. The message is safe to
 * show to end users; never put secrets or internal details into it.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;

    public ApiException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
