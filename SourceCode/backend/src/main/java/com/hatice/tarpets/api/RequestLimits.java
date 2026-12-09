package com.hatice.tarpets.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.web.filter.OncePerRequestFilter;

final class RequestLimits extends OncePerRequestFilter {
    private enum Policy {
        LOGIN(40), REGISTER(24), QUOTE(120), ORDER(90);

        final int perClient;
        Policy(int perClient) { this.perClient = perClient; }
    }

    private static final int BODY_LIMIT = 16_384;
    private static final long MINUTE = TimeUnit.MINUTES.toNanos(1);
    private final CloudDemoAccess access;
    private final Map<Policy, Map<String, Integer>> counts = new HashMap<>();
    private final Map<Policy, Integer> totals = new HashMap<>();
    private long minute = System.nanoTime() / MINUTE;

    RequestLimits(CloudDemoAccess access) {
        this.access = access;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!access.allows(request.getHeader(CloudDemoAccess.HEADER))) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return;
        }

        var path = request.getServletPath();
        var policy = switch (path) {
            case "/api/login" -> Policy.LOGIN;
            case "/api/register" -> Policy.REGISTER;
            case "/api/cart-quote" -> Policy.QUOTE;
            case "/api/create-checkout-session", "/api/orders" -> Policy.ORDER;
            default -> path.startsWith("/api/checkout/") || path.startsWith("/api/orders/") ? Policy.ORDER : null;
        };
        var method = request.getMethod();
        if (policy != null && !method.equals("OPTIONS") && !allow(policy, request.getRemoteAddr())) {
            response.setHeader("Retry-After", "60");
            response.setStatus(429);
            return;
        }

        if (method.equals("POST") || method.equals("PUT")) {
            int limit = path.equals("/api/stripe/webhook") ? 131_072 : BODY_LIMIT;
            if (request.getContentLengthLong() > limit) {
                response.setStatus(413);
                return;
            }
            byte[] body = request.getInputStream().readNBytes(limit + 1);
            if (body.length > limit) {
                response.setStatus(413);
                return;
            }
            chain.doFilter(new BufferedRequest(request, body), response);
            return;
        }
        chain.doFilter(request, response);
    }

    private synchronized boolean allow(Policy policy, String client) {
        long current = System.nanoTime() / MINUTE;
        if (current != minute) {
            counts.clear();
            totals.clear();
            minute = current;
        }
        int total = totals.getOrDefault(policy, 0);
        if (total >= policy.perClient * 8) return false;
        var clients = counts.computeIfAbsent(policy, ignored -> new HashMap<>());
        int count = clients.getOrDefault(client, 0);
        if (count >= policy.perClient) return false;
        clients.put(client, count + 1);
        totals.put(policy, total + 1);
        return true;
    }

    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        BufferedRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            var bytes = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return bytes.read(); }
                @Override public int read(byte[] dest, int offset, int length) { return bytes.read(dest, offset, length); }
                @Override public boolean isFinished() { return bytes.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) {
                    throw new IllegalStateException("TarPets API request bodies are read synchronously");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
