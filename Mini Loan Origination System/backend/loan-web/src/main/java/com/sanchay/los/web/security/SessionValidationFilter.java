package com.sanchay.los.web.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sanchay.los.config.LosProperties;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Re-checks every signed-in request against the database: a session ends as soon as its user is disabled
 * or removed, their roles change, or their password is changed elsewhere (administrator reset), and in any
 * case {@code los.security.session-max-hours} after sign-in. The idle timeout is the servlet session timeout.
 * Revoked sessions are invalidated and answered with 401 SESSION_REVOKED.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 20)
public class SessionValidationFilter extends OncePerRequestFilter {
    /** Public auth endpoints: a revoked session is dropped silently and the request continues anonymously. */
    private static final Set<String> PUBLIC_AUTH = Set.of("/api/v1/auth/login", "/api/v1/auth/me", "/api/v1/auth/csrf",
            "/api/v1/auth/config", "/api/v1/auth/logout");
    private final UserService users;
    private final AuditService audit;
    private final ObjectMapper mapper;
    private final Duration maxAge;

    public SessionValidationFilter(UserService users, AuditService audit, ObjectMapper mapper, LosProperties props) {
        this.users = users;
        this.audit = audit;
        this.mapper = mapper;
        this.maxAge = Duration.ofHours(props.sessionMaxHours());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !(uri.startsWith("/api/") || uri.startsWith("/actuator/") || uri.startsWith("/v3/api-docs"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LosPrincipal p) {
            Optional<String> reason = p.authenticatedAt() == null || Instant.now().isAfter(p.authenticatedAt().plus(maxAge))
                    ? Optional.of("Session older than " + maxAge.toHours() + " hours")
                    : users.sessionRevocationReason(p.userCode(), p.roles(), p.accountVersion());
            if (reason.isPresent()) {
                audit.record(AuditService.LOGOUT, new RequestContext(p.userCode(), p.roles(), CurrentUser.clientIp(request),
                        CurrentUser.userAgent(request)), "user/" + p.userCode(), "Session revoked: " + reason.get(), true);
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                SecurityContextHolder.clearContext();
                if (PUBLIC_AUTH.contains(request.getRequestURI())) {
                    chain.doFilter(request, response);
                    return;
                }
                SecurityConfig.problem(response, mapper, HttpStatus.UNAUTHORIZED, "SESSION_REVOKED",
                        "Your session has ended (" + reason.get().toLowerCase() + "). Please sign in again.", request);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
