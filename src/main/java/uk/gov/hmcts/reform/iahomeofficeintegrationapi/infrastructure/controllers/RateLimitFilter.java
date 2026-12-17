package uk.gov.hmcts.reform.iahomeofficeintegrationapi.infrastructure.controllers;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimitFilter implements Filter {

    private static final int MAX_REQUESTS = 20;
    private static final long WINDOW_MS = 60_000;
    private final Clock clock;

    public RateLimitFilter() {
        this(Clock.systemUTC());
    }

    RateLimitFilter(Clock clock) {
        this.clock = clock;
    }

    private final ConcurrentHashMap<String, RequestWindow> requestCounts =
        new ConcurrentHashMap<>();

    private static class RequestWindow {
        int count;
        long startTime;

        RequestWindow(long startTime) {
            this.count = 1;
            this.startTime = startTime;
        }
    }

    @Override
    public void doFilter(ServletRequest request,
                         ServletResponse response,
                         FilterChain chain)
        throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String clientIp = httpRequest.getRemoteAddr();
        long currentTime = clock.millis();

        // Reset count after 60 seconds
        RequestWindow window = requestCounts.compute(clientIp, (ip, existing) -> {
            if (existing == null ||
                currentTime - existing.startTime >= WINDOW_MS) {
                return new RequestWindow(currentTime);
            }

            existing.count++;
            return existing;
        });

        if (window.count > this.MAX_REQUESTS) {
            httpResponse.setStatus(429);
            httpResponse.getWriter().write(
                "Too many requests. Please try again later."
            );
            return;
        }

        chain.doFilter(request, response);
    }
}
