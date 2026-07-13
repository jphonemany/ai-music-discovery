package com.aimusicdiscovery.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    public RestClient spotifyAccountsRestClient() {
        return RestClient.builder()
            .baseUrl("https://accounts.spotify.com")
            .build();
    }

    @Bean
    public RestClient spotifyApiRestClient() {
        return RestClient.builder()
            .baseUrl("https://api.spotify.com/v1")
            .build();
    }
}
