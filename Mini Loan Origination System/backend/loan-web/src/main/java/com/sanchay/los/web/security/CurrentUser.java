package com.sanchay.los.web.security;

import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.exception.AuthenticationException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Builds the core RequestContext (user, roles, IP, user agent) for the current HTTP request. */
@Component
public class CurrentUser {

    public LosPrincipal principal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LosPrincipal p)) {
            throw new AuthenticationException("UNAUTHENTICATED", "Please sign in to continue");
        }
        return p;
    }

    public RequestContext context(HttpServletRequest request) {
        LosPrincipal p = principal();
        return new RequestContext(p.userCode(), p.roles(), clientIp(request), userAgent(request));
    }

    /** Uses X-Forwarded-For only when Spring's forwarded-header handling is configured (behind the TLS proxy). */
    public static String clientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    public static String userAgent(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        return ua == null ? null : ua.length() > 300 ? ua.substring(0, 300) : ua;
    }
}
