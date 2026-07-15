package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

class LoginRateLimitFilterTest {

    // A fresh MockHttpServletRequest per iteration, all sharing the same
    // remote address, mirrors reality (each real HTTP request is a distinct
    // object) - OncePerRequestFilter marks a request "already filtered" via a
    // request attribute after the first pass, so reusing one request object
    // across iterations would silently skip doFilterInternal on every
    // subsequent call and make the test pass for the wrong reason.

    @Test
    void requestsUnderTheLimitPassThroughToTheFilterChain() throws Exception {
        LoginRateLimitFilter filter = new LoginRateLimitFilter();
        FilterChain chain = mock(FilterChain.class);
        int passedThrough = 0;

        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr("10.0.0.1");
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, chain);
            if (response.getStatus() == 200) {
                passedThrough++;
            }
        }

        assertThat(passedThrough).isEqualTo(10);
        verify(chain, times(10)).doFilter(any(), any());
    }

    @Test
    void the11thRequestFromTheSameIpWithinAMinuteIsRejectedWith429AndTheErrorEnvelope() throws Exception {
        LoginRateLimitFilter filter = new LoginRateLimitFilter();
        FilterChain chain = mock(FilterChain.class);

        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr("10.0.0.2");
            filter.doFilter(request, new MockHttpServletResponse(), chain);
        }

        MockHttpServletRequest blockedRequest = new MockHttpServletRequest();
        blockedRequest.setRemoteAddr("10.0.0.2");
        MockHttpServletResponse blockedResponse = new MockHttpServletResponse();
        filter.doFilter(blockedRequest, blockedResponse, chain);

        assertThat(blockedResponse.getStatus()).isEqualTo(429);
        assertThat(blockedResponse.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
        verify(chain, times(10)).doFilter(any(), any());
    }

    @Test
    void differentIpsAreRateLimitedIndependently() throws Exception {
        LoginRateLimitFilter filter = new LoginRateLimitFilter();
        FilterChain chain = mock(FilterChain.class);

        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr("10.0.0.3");
            filter.doFilter(request, new MockHttpServletResponse(), chain);
        }

        MockHttpServletRequest requestB = new MockHttpServletRequest();
        requestB.setRemoteAddr("10.0.0.4");
        MockHttpServletResponse responseB = new MockHttpServletResponse();
        filter.doFilter(requestB, responseB, chain);

        assertThat(responseB.getStatus()).isEqualTo(200);
    }
}
