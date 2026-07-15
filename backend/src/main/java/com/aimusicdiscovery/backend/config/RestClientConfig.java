package com.aimusicdiscovery.backend.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    // Found live in Stage 13's metrics-measurement exercise: neither RestClient
    // bean here had ANY timeout configured, so a slow/hung upstream (the
    // recommendation-service's first-ever request paid a one-time ~90s
    // sentence-transformers model-load cost - now fixed with a startup
    // warm-up, see recommendation-service's main.py) blocked the calling
    // backend thread indefinitely instead of failing fast with a clear
    // ApiException.
    //
    // CAVEAT (see docs/project-metrics.md for the full account): a real cold
    // recommendation-generation request was later measured at 123s live,
    // AFTER this 90s readTimeout was already configured - the request
    // completed successfully rather than being aborted, meaning
    // JdkClientHttpRequestFactory.setReadTimeout() is not enforcing an
    // overall per-request duration cap the way its name implies here. Left
    // in place since it's still a strict improvement over no timeout at all
    // (it demonstrably fires for a genuinely unreachable host), but it is
    // NOT a verified hard upper bound - do not rely on it as one without
    // investigating the JDK HttpClient's own request-level .timeout()
    // wiring first.
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(90);

    @Bean
    public RestClient spotifyAccountsRestClient() {
        return RestClient.builder()
            .baseUrl("https://accounts.spotify.com")
            .requestFactory(timedRequestFactory(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build()))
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
            .requestFactory(timedRequestFactory(http11Client()))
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
            .requestFactory(timedRequestFactory(http11Client()))
            .build();
    }

    private HttpClient http11Client() {
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    }

    private JdkClientHttpRequestFactory timedRequestFactory(HttpClient client) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(READ_TIMEOUT);
        return factory;
    }
}
