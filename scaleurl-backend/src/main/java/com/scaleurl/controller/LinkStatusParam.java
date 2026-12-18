package com.scaleurl.controller;

import java.util.Locale;

import com.scaleurl.entity.LinkStatus;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;

final class LinkStatusParam {

    private LinkStatusParam() {
    }

    static LinkStatus parse(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("all")) {
            return null;
        }
        try {
            return LinkStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "status must be one of active, expired, disabled");
        }
    }
}
