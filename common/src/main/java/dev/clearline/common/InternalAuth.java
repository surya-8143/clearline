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
    private final OperatorTokens operators;

    public InternalAuth(@Value("${SERVICE_TOKEN}") String token, OperatorTokens operators) {
        this.operators = operators;
        if (token.isBlank()) throw new IllegalArgumentException("Missing service token");
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var path = request.getRequestURI();
        if(path.contains("%") || path.contains(";") || path.contains("//") || path.contains("\\")) {
            response.sendError(400); return;
        }
        boolean publicRoute = path.equals("/actuator/health") || path.equals("/v1/payments")
                || path.matches("/v1/payments/[0-9a-fA-F-]{36}");
        if (path.startsWith("/admin/")) {
            var jwt = operators.authenticate(request.getHeader("Authorization"));
            if (jwt == null) { response.sendError(401); return; }
            var roles = jwt.getClaimAsStringList("roles");
            boolean read = "GET".equals(request.getMethod());
            if (roles == null || !(roles.contains("OPS") || (read && roles.contains("AUDITOR")))) {
                response.sendError(403); return;
            }
            request.setAttribute("actor", jwt.getSubject());
        } else if (!publicRoute) {
            var supplied = request.getHeader("X-Service-Token");
            if (supplied == null || !MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8))) {
                response.sendError(401);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
