package uk.gov.hmcts.reform.iahomeofficeintegrationapi.infrastructure.controllers;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimitFilterTest {

    private static final String CLIENT_IP = "192.168.1.1";
    private static final String OTHER_CLIENT_IP = "192.168.1.2";
    private static final String TOO_MANY_REQUESTS =
        "Too many requests. Please try again later.";

    private static final long WINDOW_MS = 60_000;

    private RateLimitFilter filter;
    private MutableClock clock;

    private HttpServletRequest request;
    private HttpServletResponse response;
    private FilterChain chain;

    private StringWriter responseBody;

    @BeforeEach
    void setUp() throws IOException {
        clock = new MutableClock(Instant.parse("2026-12-15T12:00:00Z").toEpochMilli());
        filter = new RateLimitFilter(clock);

        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        chain = mock(FilterChain.class);

        responseBody = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(responseBody));

        when(request.getRemoteAddr()).thenReturn(CLIENT_IP);
    }

    @Test
    void shouldAllowFirstRequest() throws Exception {
        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void shouldAllowAllTwentyRequestsWithinWindow() throws Exception {
        for (int i = 0; i < 20; i++) {
            filter.doFilter(request, response, chain);
        }

        verify(chain, times(20)).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void shouldRejectTwentyFirstRequest() throws Exception {
        for (int i = 0; i < 21; i++) {
            filter.doFilter(request, response, chain);
        }

        verify(chain, times(20)).doFilter(request, response);
        verify(response).setStatus(429);

        assertThat(responseBody.toString()).isEqualTo(TOO_MANY_REQUESTS);
    }

    @Test
    void shouldNotInvokeFilterChainWhenRequestIsRejected() throws Exception {
        for (int i = 0; i < 20; i++) {
            filter.doFilter(request, response, chain);
        }

        filter.doFilter(request, response, chain);

        verify(chain, times(20)).doFilter(request, response);
    }

    @Test
    void shouldMaintainSeparateLimitsForDifferentIpAddresses() throws Exception {
        for (int i = 0; i < 20; i++) {
            filter.doFilter(request, response, chain);
        }

        HttpServletRequest otherRequest = mock(HttpServletRequest.class);
        when(otherRequest.getRemoteAddr()).thenReturn(OTHER_CLIENT_IP);

        filter.doFilter(otherRequest, response, chain);

        verify(chain, times(21)).doFilter(any(), any());
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void shouldResetRequestCountAfterWindowExpires() throws Exception {
        for (int i = 0; i < 20; i++) {
            filter.doFilter(request, response, chain);
        }

        clock.advance(WINDOW_MS);

        filter.doFilter(request, response, chain);

        verify(chain, times(21)).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void shouldResetRequestCountWhenWindowIsExceeded() throws Exception {
        for (int i = 0; i < 20; i++) {
            filter.doFilter(request, response, chain);
        }

        clock.advance(WINDOW_MS + 1);

        filter.doFilter(request, response, chain);

        verify(chain, times(21)).doFilter(request, response);
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void shouldContinueRejectingRequestsUntilWindowExpires() throws Exception {
        for (int i = 0; i < 22; i++) {
            filter.doFilter(request, response, chain);
        }

        verify(chain, times(20)).doFilter(request, response);
        verify(response, times(2)).setStatus(429);
    }

    @Test
    void shouldAllowRequestsAgainAfterWindowExpiresFollowingRejection() throws Exception {
        for (int i = 0; i < 21; i++) {
            filter.doFilter(request, response, chain);
        }

        clock.advance(WINDOW_MS);

        filter.doFilter(request, response, chain);

        verify(chain, times(21)).doFilter(request, response);
        verify(response).setStatus(429);
    }

    private static class MutableClock extends Clock {

        private final AtomicLong currentTimeMillis;

        MutableClock(long initialTimeMillis) {
            this.currentTimeMillis = new AtomicLong(initialTimeMillis);
        }

        void advance(long millis) {
            currentTimeMillis.addAndGet(millis);
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis());
        }

        @Override
        public long millis() {
            return currentTimeMillis.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}
