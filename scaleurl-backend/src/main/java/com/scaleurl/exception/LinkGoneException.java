package com.scaleurl.exception;

/** Raised when a short link exists but must not redirect (expired or disabled): HTTP 410. */
public class LinkGoneException extends ApiException {

    private LinkGoneException(ErrorCode code, String message) {
        super(code, message);
    }

    public static LinkGoneException expired() {
        return new LinkGoneException(ErrorCode.LINK_EXPIRED, "This link has expired");
    }

    public static LinkGoneException disabled() {
        return new LinkGoneException(ErrorCode.LINK_DISABLED, "This link has been disabled by its owner");
    }
}
