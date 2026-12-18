package com.scaleurl.security;

import java.security.Principal;
import java.util.UUID;

import com.scaleurl.entity.Role;

/**
 * Authenticated principal reconstructed from a validated access token.
 * {@code sessionId} is the refresh-token family the access token was issued for.
 */
public record AuthUser(UUID id, String email, Role role, UUID sessionId) implements Principal {

    @Override
    public String getName() {
        return id.toString();
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
