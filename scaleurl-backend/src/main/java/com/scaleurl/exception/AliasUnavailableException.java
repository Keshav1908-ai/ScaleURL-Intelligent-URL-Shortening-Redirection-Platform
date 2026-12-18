package com.scaleurl.exception;

public class AliasUnavailableException extends ApiException {

    public AliasUnavailableException(String alias) {
        super(ErrorCode.ALIAS_UNAVAILABLE, "The alias '" + alias + "' is already taken");
    }
}
