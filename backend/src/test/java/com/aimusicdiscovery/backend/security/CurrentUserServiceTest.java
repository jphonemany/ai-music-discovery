package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.web.error.ApiException;

@ExtendWith(MockitoExtension.class)
class CurrentUserServiceTest {

    @Mock
    private UserRepository userRepository;

    private CurrentUserService currentUserService;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void require_throwsUnauthorizedWhenNoSessionIsSet() {
        currentUserService = new CurrentUserService(userRepository);

        assertThatThrownBy(() -> currentUserService.require())
            .isInstanceOf(ApiException.class)
            .satisfies(e -> {
                assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                assertThat(((ApiException) e).getCode()).isEqualTo("UNAUTHORIZED");
            });
    }

    @Test
    void require_throwsUnauthorizedWhenSessionUserIdNoLongerExists_deletedAccountMidSession() {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(99L, null, java.util.List.of()));
        when(userRepository.findById(99L)).thenReturn(Optional.empty());
        currentUserService = new CurrentUserService(userRepository);

        assertThatThrownBy(() -> currentUserService.require())
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void require_returnsTheUserWhenAuthenticatedAndFound() {
        User user = new User("spotify-user-1");
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(5L, null, java.util.List.of()));
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        currentUserService = new CurrentUserService(userRepository);

        assertThat(currentUserService.require()).isSameAs(user);
    }
}
