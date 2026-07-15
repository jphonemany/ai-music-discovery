package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class SecurityUtilsTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void currentUserId_returnsNullWhenNoAuthenticationSet() {
        assertThat(SecurityUtils.currentUserId()).isNull();
    }

    @Test
    void currentUserId_returnsNullWhenAuthenticationIsNotAuthenticated() {
        Authentication unauthenticated =
            new UsernamePasswordAuthenticationToken(42L, null, java.util.List.of());
        unauthenticated.setAuthenticated(false);
        SecurityContextHolder.getContext().setAuthentication(unauthenticated);

        assertThat(SecurityUtils.currentUserId()).isNull();
    }

    @Test
    void currentUserId_returnsNullWhenPrincipalIsNotALong() {
        // The app never sets up this shape in practice (see class javadoc -
        // there's no UserDetailsService/local login), but Spring Security's
        // anonymous-auth filter puts a String ("anonymousUser") principal in
        // the context by default if this class were ever hit unauthenticated
        // through the full filter chain - must not be misread as a user id.
        Authentication anonymous =
            new UsernamePasswordAuthenticationToken("anonymousUser", null,
                java.util.List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        SecurityContextHolder.getContext().setAuthentication(anonymous);

        assertThat(SecurityUtils.currentUserId()).isNull();
    }

    @Test
    void currentUserId_returnsThePrincipalWhenAuthenticatedWithALongPrincipal() {
        Authentication authentication = new UsernamePasswordAuthenticationToken(
            7L, null, java.util.List.of(new SimpleGrantedAuthority("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        assertThat(SecurityUtils.currentUserId()).isEqualTo(7L);
    }
}
