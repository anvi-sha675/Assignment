package com.sanchay.los.web.controller;

import com.sanchay.los.config.LosProperties;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.AuthenticationException;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.UserService;
import com.sanchay.los.web.dto.Requests;
import com.sanchay.los.web.dto.Views;
import com.sanchay.los.web.security.CurrentUser;
import com.sanchay.los.web.security.LoginRateLimiter;
import com.sanchay.los.web.security.LosPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Session login / logout / current user / password change. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
public class AuthController {
    private final UserService users;
    private final AuditService audit;
    private final SecurityContextRepository contextRepository;
    private final CookieCsrfTokenRepository csrfRepository;
    private final LoginRateLimiter limiter;
    private final CurrentUser currentUser;
    private final LosProperties props;

    public AuthController(UserService users, AuditService audit, SecurityContextRepository contextRepository,
                          CookieCsrfTokenRepository csrfRepository, LoginRateLimiter limiter, CurrentUser currentUser,
                          LosProperties props) {
        this.users = users;
        this.audit = audit;
        this.contextRepository = contextRepository;
        this.csrfRepository = csrfRepository;
        this.limiter = limiter;
        this.currentUser = currentUser;
        this.props = props;
    }

    /** Ensures the XSRF-TOKEN cookie is issued; the SPA calls this before the first POST. */
    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "parameterName", token.getParameterName());
    }

    /** Public branding / environment info for the login screen. Demo credentials only in the demo profile. */
    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("brand", props.brandName());
        m.put("profile", props.profile());
        m.put("sessionTimeoutMinutes", props.sessionIdleMinutes());
        // the demo password is never served unless explicitly enabled (LOS_SHOW_DEMO_CREDENTIALS=true, demo profile)
        if (props.showDemoCredentials() && props.demoUserPassword() != null) {
            m.put("demoUsers", List.of(
                    Map.of("userCode", "LO.ANITA", "role", "Loan Officer"), Map.of("userCode", "LO.RAVI", "role", "Loan Officer"),
                    Map.of("userCode", "RV.MEERA", "role", "Reviewer"), Map.of("userCode", "RV.SANJAY", "role", "Reviewer"),
                    Map.of("userCode", "CO.FARHAN", "role", "Credit Officer"), Map.of("userCode", "DO.KAVYA", "role", "Disbursement Officer"),
                    Map.of("userCode", "AU.VIKRAM", "role", "Auditor"), Map.of("userCode", "ADMIN", "role", "Administrator")));
            m.put("demoPassword", props.demoUserPassword());
        }
        return m;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody Requests.Login body, HttpServletRequest request, HttpServletResponse response) {
        String ip = CurrentUser.clientIp(request);
        if (!limiter.tryAcquire(ip)) {
            audit.record(AuditService.LOGIN_FAILURE, new RequestContext(body.userCode().trim().toUpperCase(), java.util.Set.of(), ip,
                    CurrentUser.userAgent(request)), "user/" + body.userCode(), "Rate limited", false);
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(limiter.retryAfterSeconds()))
                    .body(Map.of("code", "RATE_LIMITED", "detail", "Too many sign-in attempts from this address. Wait a few seconds."));
        }
        AppUser u = users.authenticate(body.userCode(), body.password(), ip, CurrentUser.userAgent(request));
        LosPrincipal principal = LosPrincipal.of(u, java.time.Instant.now());
        Authentication auth = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                u.roles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r.name())).toList());
        // session fixation protection: new session id; fresh CSRF token for the authenticated session
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            request.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        csrfRepository.saveToken(csrfRepository.generateToken(request), request, response);
        return ResponseEntity.ok(me(principal));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LosPrincipal p) {
            audit.record(AuditService.LOGOUT, new RequestContext(p.userCode(), p.roles(), CurrentUser.clientIp(request),
                    CurrentUser.userAgent(request)), "user/" + p.userCode(), "Signed out", true);
        }
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        csrfRepository.saveToken(null, request, response);
        return ResponseEntity.noContent().build();
    }

    /** Current user, or 204 when nobody is signed in (so the SPA can check without a 401 in the console). */
    @GetMapping("/me")
    public ResponseEntity<Views.Me> me() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LosPrincipal p)) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(me(p));
    }

    private static Views.Me me(LosPrincipal p) {
        return new Views.Me(p.userCode(), p.fullName(), p.branchCode(), p.roles(), p.mustChangePassword());
    }

    @PostMapping("/change-password")
    public Views.Me changePassword(@Valid @RequestBody Requests.ChangePassword body, HttpServletRequest request,
                                   HttpServletResponse response) {
        LosPrincipal p = currentUser.principal();
        users.changePassword(p.userCode(), body.currentPassword(), body.newPassword(), currentUser.context(request));
        LosPrincipal updated = p.withPasswordChanged(users.find(p.userCode()).version());
        Authentication old = SecurityContextHolder.getContext().getAuthentication();
        if (old == null) {
            throw new AuthenticationException("UNAUTHENTICATED", "Please sign in to continue");
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(updated, null, old.getAuthorities()));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        return me(updated);
    }

    static boolean has(LosPrincipal p, Role r) {
        return p.roles().contains(r);
    }
}
