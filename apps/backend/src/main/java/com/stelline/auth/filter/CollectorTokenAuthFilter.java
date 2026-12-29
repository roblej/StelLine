package com.stelline.auth.filter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.filter.OncePerRequestFilter;

import com.stelline.auth.config.CollectorAuthProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

public class CollectorTokenAuthFilter extends OncePerRequestFilter {

    private static final Logger log =
            LoggerFactory.getLogger(CollectorTokenAuthFilter.class);

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final Set<String> PROTECTED_PATHS = Set.of(
            "/api/v1/notifications/naver-cafe",
            "/api/v1/notifications/heartbeat"
    );

    private final CollectorAuthProperties properties;
    private final ObjectMapper objectMapper;

    public CollectorTokenAuthFilter(
            CollectorAuthProperties properties,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        if (!properties.isEnabled()) {
            log.warn("Collector token auth is disabled until COLLECTOR_API_TOKEN is configured.");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        return !isProtectedPath(request.getServletPath())
                && !isProtectedPath(request.getRequestURI());
    }

    private boolean isProtectedPath(String path) {
        return path != null && PROTECTED_PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!properties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String authorization = request.getHeader(AUTHORIZATION_HEADER);
        if (!hasValidBearerToken(authorization)) {
            writeUnauthorized(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean hasValidBearerToken(String authorization) {
        if (authorization == null
                || !authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return false;
        }
        String actual = authorization.substring(BEARER_PREFIX.length()).trim();
        if (actual.isEmpty()) {
            return false;
        }
        byte[] expectedBytes = properties.normalizedToken().getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = actual.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, actualBytes);
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                "컬렉터 인증이 필요합니다."
        );
        problem.setTitle("Unauthorized");
        problem.setType(URI.create(
                "https://stelline.local/problems/collector-authentication-failed"
        ));
        objectMapper.writeValue(response.getWriter(), problem);
    }
}
