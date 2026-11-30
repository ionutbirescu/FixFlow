package com.fixflow.write.logging;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Logs one line per request when it finishes: method, path, status and time, e.g.
 * {@code POST /reports -> 202 (48 ms)}. Runs before the security filters, so refused requests are logged too.
 *
 * <p>Every request gets a request ID: the caller's {@value #HEADER} if it sent a sensible one, else a new one.
 * It is echoed in the response header and put in the log's MDC as {@value #MDC_KEY}, so every log line of a
 * request (on the upload pool too) can be found together.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        String requestId = requestId(request);
        response.setHeader(HEADER, requestId);
        MDC.put(MDC_KEY, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            if (request.isAsyncStarted()) {
                // An upload: the response is written later, on another thread
                request.getAsyncContext().addListener(new LogWhenDone(request, response, start, requestId));
            } else {
                logRequest(request, response.getStatus(), start);
            }
            MDC.remove(MDC_KEY);
        }
    }

    private static String requestId(HttpServletRequest request) {
        String sent = request.getHeader(HEADER);
        return sent != null && VALID_ID.matcher(sent).matches() ? sent : UUID.randomUUID().toString().substring(0, 8);
    }

    private static void logRequest(HttpServletRequest request, int status, long start) {
        long millis = (System.nanoTime() - start) / 1_000_000;
        String query = request.getQueryString() == null ? "" : "?" + request.getQueryString();
        if (status >= 500) {
            log.warn("{} {}{} -> {} ({} ms)", request.getMethod(), request.getRequestURI(), query, status, millis);
        } else {
            log.info("{} {}{} -> {} ({} ms)", request.getMethod(), request.getRequestURI(), query, status, millis);
        }
    }

    private record LogWhenDone(HttpServletRequest request, HttpServletResponse response, long start, String requestId)
            implements AsyncListener {

        @Override
        public void onComplete(AsyncEvent event) {
            MDC.put(MDC_KEY, requestId);
            try {
                logRequest(request, response.getStatus(), start);
            } finally {
                MDC.remove(MDC_KEY);
            }
        }

        @Override
        public void onTimeout(AsyncEvent event) {
            // onComplete follows with the final status
        }

        @Override
        public void onError(AsyncEvent event) {
            // onComplete follows with the final status
        }

        @Override
        public void onStartAsync(AsyncEvent event) {
            event.getAsyncContext().addListener(this);
        }
    }
}
