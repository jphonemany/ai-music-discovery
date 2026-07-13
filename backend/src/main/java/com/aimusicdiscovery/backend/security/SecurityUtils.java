package com.aimusicdiscovery.backend.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The app doesn't use Spring Security's UserDetailsService (there's no local
 * password auth) - the Authentication principal set after a successful OAuth
 * callback is just our internal User.id (Long). This centralizes reading it
 * back out.
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        return principal instanceof Long id ? id : null;
    }
}
