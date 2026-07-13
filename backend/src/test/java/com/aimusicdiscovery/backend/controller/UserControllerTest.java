package com.aimusicdiscovery.backend.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.aimusicdiscovery.backend.config.SecurityConfig;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;

@WebMvcTest(controllers = UserController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private UserRepository userRepository;

    @Test
    void me_withoutSession_isRejected() throws Exception {
        mockMvc.perform(get("/api/users/me"))
            .andExpect(status().is4xxClientError());
    }

    @Test
    void me_withAuthenticatedSession_returnsProfile() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        user.setDisplayName("Authenticated User");
        when(userRepository.findById(3L)).thenReturn(Optional.of(user));

        Authentication auth = new UsernamePasswordAuthenticationToken(
            3L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mockMvc.perform(get("/api/users/me").with(authentication(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Authenticated User"))
            .andExpect(jsonPath("$.spotifyUserId").value("spotify-user-3"));
    }
}
