package com.aimusicdiscovery.backend.config;

import java.net.http.HttpClient;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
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

    /**
     * Forces HTTP/1.1: the JDK HttpClient RestClient defaults to (via its
     * standard request-factory auto-detection) attempts an HTTP/2 upgrade by
     * default, and uvicorn (HTTP/1.1-only) doesn't complete that handshake the
     * way the client expects - confirmed via a real request that the POST body
     * silently arrives empty on the Python side (FastAPI's "Field required,
     * input: null") even though RestClient correctly serializes and attaches
     * the body locally. Spotify's endpoints (the other two clients above) are
     * HTTPS and negotiate this transparently, so they don't hit it.
     */
    @Bean
    public RestClient recommendationServiceRestClient(
        @Value("${app.recommendation-service.base-url}") String baseUrl
    ) {
        HttpClient jdkClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .build();
        return RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(new JdkClientHttpRequestFactory(jdkClient))
            .build();
    }
}
