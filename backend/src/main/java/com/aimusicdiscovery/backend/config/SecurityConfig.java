package com.aimusicdiscovery.backend.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.aimusicdiscovery.backend.security.LoginRateLimitFilter;

/**
 * Session-cookie auth, not Spring Security's OAuth2Login autoconfig: the
 * Spotify OAuth dance is implemented by hand in SpotifyOAuthService/AuthController
 * against our documented /api/auth/* contract, with our own PKCE/state handling
 * and AES-256-GCM encryption at rest (see docs/security-oauth.md). After a
 * successful callback, AuthController writes an Authentication (principal =
 * internal User.id) into the HttpSession via securityContextRepository below;
 * every other endpoint just requires an authenticated session.
 *
 * CSRF is disabled: this API is only ever called by the SPA over CORS with a
 * locked-down origin list and a SameSite=Lax session cookie, not from a plain
 * HTML form on another site. See docs/security-oauth.md for the trade-off.
 */
@Configuration
public class SecurityConfig {

    @Value("${app.cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * Registered at the servlet-container level (not Spring Security's filter
     * chain) so it runs regardless of the authorizeHttpRequests rules below -
     * scoped by urlPatterns to just the login endpoint (see
     * LoginRateLimitFilter's javadoc for why this one endpoint).
     */
    @Bean
    public FilterRegistrationBean<LoginRateLimitFilter> loginRateLimitFilter() {
        FilterRegistrationBean<LoginRateLimitFilter> registration = new FilterRegistrationBean<>(new LoginRateLimitFilter());
        registration.addUrlPatterns("/api/auth/spotify/login");
        return registration;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, SecurityContextRepository securityContextRepository)
        throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .securityContext(context -> context.securityContextRepository(securityContextRepository))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                .requestMatchers("/api/auth/**").permitAll()
                .anyRequest().authenticated());
        return http.build();
    }

    private CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(allowedOrigins.split(",")));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
