package com.scaleurl.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Applies a named rate-limit policy (see {@code app.rate-limit.policies}).
 * Authenticated callers are limited per user with {@link #value()}; anonymous
 * callers per client IP with {@link #anonymous()} (falls back to {@code value}).
 * API endpoints without this annotation get the default {@code api} policy.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {

    String value();

    String anonymous() default "";
}
