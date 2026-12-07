package dev.clearline.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class InternalAuth extends OncePerRequestFilter {
    private final byte[] token;

    public InternalAuth(@Value("${SERVICE_TOKEN}") String token) {
        if (token.isBlank()) throw new IllegalArgumentException("Missing service token");
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var path = request.getRequestURI();
        boolean publicRoute = path.equals("/actuator/health") || path.equals("/v1/payments")
                || path.matches("/v1/payments/[0-9a-fA-F-]{36}");
        if (!publicRoute) {
            var supplied = request.getHeader("X-Service-Token");
            if (supplied == null || !MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8))) {
                response.sendError(401);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
