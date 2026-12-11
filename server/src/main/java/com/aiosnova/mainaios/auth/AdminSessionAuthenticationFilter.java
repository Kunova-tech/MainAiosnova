package com.aiosnova.mainaios.auth;

import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;

import com.aiosnova.mainaios.auth.AdminSessionRepository.AuthenticatedAdminSession;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

@Component
public class AdminSessionAuthenticationFilter extends OncePerRequestFilter {

    public static final String SESSION_ATTRIBUTE = "com.aiosnova.mainaios.auth.authenticatedAdminSession";

    private static final Pattern BEARER_TOKEN = Pattern.compile("(?i)Bearer +([A-Za-z0-9_-]{43})");

    private static final PathPattern SESSION_PATH = PathPatternParser.defaultInstance.parse("/api/auth/session");

    private static final PathPattern LOGOUT_PATH = PathPatternParser.defaultInstance.parse("/api/auth/logout");

    private static final PathPattern ADMIN_PATH = PathPatternParser.defaultInstance.parse("/api/admin/**");

    private final Optional<AdminSessionRepository> sessions;

    public AdminSessionAuthenticationFilter(Optional<AdminSessionRepository> sessions) {
        this.sessions = sessions;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        var path = ServletRequestPathUtils.parseAndCache(request).pathWithinApplication();
        return !SESSION_PATH.matches(path)
                && !LOGOUT_PATH.matches(path)
                && !ADMIN_PATH.matches(path);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null) {
            reject(response);
            return;
        }

        var bearer = BEARER_TOKEN.matcher(authorization);
        if (!bearer.matches()) {
            reject(response);
            return;
        }

        String tokenHash = EmailOtpService.hashTicket(bearer.group(1));
        AuthenticatedAdminSession session = sessions
                .flatMap(repository -> repository.findAuthenticatedByTokenHash(tokenHash))
                .orElse(null);

        if (session == null) {
            reject(response);
            return;
        }

        request.setAttribute(SESSION_ATTRIBUTE, session);
        filterChain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response) {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    }
}