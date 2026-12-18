package com.scaleurl.dto.request;

final class ValidationPatterns {

    /** At least 8 characters with an upper-case letter, a lower-case letter and a digit. */
    static final String PASSWORD = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,72}$";
    static final String PASSWORD_MESSAGE =
            "Password must be 8-72 characters and include an upper-case letter, a lower-case letter and a number";
    /** Requires a dot in the domain part (jakarta @Email alone accepts "a@b"). */
    static final String EMAIL = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$";

    private ValidationPatterns() {
    }
}
