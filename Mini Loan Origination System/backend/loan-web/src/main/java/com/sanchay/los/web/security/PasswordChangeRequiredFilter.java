package com.sanchay.los.web.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/** Users flagged must_change_password can only call the auth endpoints until they change it. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {
    private static final Set<String> ALLOWED = Set.of("/api/v1/auth/me", "/api/v1/auth/change-password",
            "/api/v1/auth/logout", "/api/v1/auth/csrf", "/api/v1/auth/config", "/api/v1/auth/login");
    private final ObjectMapper mapper;

    public PasswordChangeRequiredFilter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/") || ALLOWED.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LosPrincipal p && p.mustChangePassword()) {
            SecurityConfig.problem(response, mapper, HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                    "Change your password before continuing", request);
            return;
        }
        chain.doFilter(request, response);
    }
}
