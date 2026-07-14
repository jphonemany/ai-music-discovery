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

    /**
     * Forces HTTP/1.1 - see recommendationServiceRestClient below for the full
     * explanation. GET-only calls against this client (all of Stage 3-8) never
     * hit it since GET requests have no body to drop; it only surfaced in
     * Stage 9 on the *first* POST-with-body through this bean
     * (SpotifyApiClient.createPlaylist), which failed with a real, consistent
     * 400 from Spotify - the request was proven correctly built locally
     * (captured the raw bytes against a local HttpServer), so the body was
     * being lost or mangled specifically on the real HTTPS hop.
     */
    @Bean
    public RestClient spotifyApiRestClient() {
        return RestClient.builder()
            .baseUrl("https://api.spotify.com/v1")
            .requestFactory(new JdkClientHttpRequestFactory(http11Client()))
            .build();
    }

    /**
     * Forces HTTP/1.1: the JDK HttpClient RestClient defaults to (via its
     * standard request-factory auto-detection) attempts an HTTP/2 upgrade by
     * default, and uvicorn (HTTP/1.1-only) doesn't complete that handshake the
     * way the client expects - confirmed via a real request that the POST body
     * silently arrives empty on the Python side (FastAPI's "Field required,
     * input: null") even though RestClient correctly serializes and attaches
     * the body locally.
     */
    @Bean
    public RestClient recommendationServiceRestClient(
        @Value("${app.recommendation-service.base-url}") String baseUrl
    ) {
        return RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(new JdkClientHttpRequestFactory(http11Client()))
            .build();
    }

    private HttpClient http11Client() {
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    }
}
