package com.oryavena.security;

import com.oryavena.common.ApiException;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

/** Loaded from the database on every request, so revocation and suspension apply immediately. */
public record CurrentUser(UUID userId, UUID sessionId, boolean platformAdmin, boolean mfa) {

    public static CurrentUser get() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getDetails() instanceof CurrentUser u) {
            return u;
        }
        throw ApiException.unauthorized("Please sign in.");
    }
}
