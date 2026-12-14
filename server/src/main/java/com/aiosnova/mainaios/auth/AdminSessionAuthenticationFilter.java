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
import org.springframework.web.util.WebUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

@Component
public class AdminSessionAuthenticationFilter extends OncePerRequestFilter {

    public static final String SESSION_ATTRIBUTE = "com.aiosnova.mainaios.auth.authenticatedAdminSession";
    static final String RESTORED_TOKEN_ATTRIBUTE = "com.aiosnova.mainaios.auth.restoredSessionToken";

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern BEARER_TOKEN = Pattern.compile("(?i)Bearer +(" + TOKEN.pattern() + ")");

    private static final PathPattern SESSION_PATH = PathPatternParser.defaultInstance.parse("/api/auth/session");

    private static final PathPattern LOGOUT_PATH = PathPatternParser.defaultInstance.parse("/api/auth/logout");

    private static final PathPattern ADMIN_PATH = PathPatternParser.defaultInstance.parse("/api/admin/**");

    private final Optional<AdminSessionRepository> sessions;
    private final AdminSessionCookie sessionCookie;

    public AdminSessionAuthenticationFilter(Optional<AdminSessionRepository> sessions, AdminSessionCookie sessionCookie) {
        this.sessions = sessions;
        this.sessionCookie = sessionCookie;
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
        var path = ServletRequestPathUtils.getParsedRequestPath(request).pathWithinApplication();
        boolean restoring = authorization == null
                && "GET".equals(request.getMethod())
                && SESSION_PATH.matches(path)
                && "1".equals(request.getHeader(AdminSessionCookie.RESTORE_HEADER));
        String token = restoring ? cookieToken(request) : bearerToken(authorization);
        AuthenticatedAdminSession session = Optional.ofNullable(token)
                .map(EmailOtpService::hashTicket)
                .flatMap(hash -> sessions.flatMap(repository -> repository.findAuthenticatedByTokenHash(hash)))
                .orElse(null);

        if (session == null) {
            boolean loggingOut = "POST".equals(request.getMethod()) && LOGOUT_PATH.matches(path);
            if (loggingOut || (restoring && token != null)) {
                response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.clear(request));
            }
            reject(response);
            return;
        }

        request.setAttribute(SESSION_ATTRIBUTE, session);
        if (restoring) {
            request.setAttribute(RESTORED_TOKEN_ATTRIBUTE, token);
        }
        filterChain.doFilter(request, response);
    }

    private static String cookieToken(HttpServletRequest request) {
        var cookie = WebUtils.getCookie(request, AdminSessionCookie.NAME);
        return cookie != null && TOKEN.matcher(cookie.getValue()).matches() ? cookie.getValue() : null;
    }

    private static String bearerToken(String authorization) {
        if (authorization == null) {
            return null;
        }
        var bearer = BEARER_TOKEN.matcher(authorization);
        return bearer.matches() ? bearer.group(1) : null;
    }

    private static void reject(HttpServletResponse response) {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    }
}
