package com.sanchay.los.web.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sanchay.los.config.LosProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.function.Supplier;

/**
 * Session login (HttpOnly, SameSite=Strict cookie), CSRF via cookie-to-header for the SPA,
 * strict security headers (CSP without inline scripts, HSTS, frame-ancestors 'none'), and
 * method security (@PreAuthorize). Unauthenticated API calls get a 401 problem+json, never a redirect.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
            + "font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'";
    /** Swagger UI ships inline styles; only served outside prod. */
    static final String CSP_DOCS = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; "
            + "font-src 'self'; connect-src 'self'; object-src 'none'; frame-ancestors 'none'";

    @Bean
    public CookieCsrfTokenRepository csrfTokenRepository(LosProperties props) {
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repo.setCookieCustomizer(c -> c.sameSite("Strict").secure(props.isProd()).path("/"));
        return repo;
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, CookieCsrfTokenRepository csrfRepo,
                                           SecurityContextRepository contextRepo, ObjectMapper mapper,
                                           LosProperties props) throws Exception {
        boolean docs = !props.isProd();
        http
                .csrf(csrf -> csrf.csrfTokenRepository(csrfRepo).csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                .securityContext(sc -> sc.securityContextRepository(contextRepo))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(f -> f.changeSessionId()))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31_536_000))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .frameOptions(f -> f.deny())
                        .contentTypeOptions(c -> {
                        })
                        .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=(), payment=()")))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf", "/api/v1/auth/config", "/api/v1/auth/me").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll();
                    auth.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll();
                    if (docs) {
                        auth.requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll();
                    }
                    // URL-level role rules (defence in depth, evaluated before request bodies are validated);
                    // @PreAuthorize on the controllers and checks in the services enforce the same rules again.
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/customers/*/kyc-reveal").hasAnyRole("CREDIT_OFFICER", "AUDITOR");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/customers", "/api/v1/applications", "/api/v1/applications/*/submit")
                            .hasRole("LOAN_OFFICER");
                    auth.requestMatchers(HttpMethod.PUT, "/api/v1/customers/*", "/api/v1/applications/*").hasRole("LOAN_OFFICER");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/applications/*/review").hasRole("REVIEWER");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/applications/*/credit-approval").hasRole("CREDIT_OFFICER");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/applications/*/disburse").hasRole("DISBURSEMENT_OFFICER");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/alerts/*/ack").hasAnyRole("REVIEWER", "ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/utilities/**").hasRole("ADMIN");
                    auth.requestMatchers("/api/v1/verification/**").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/admin/business-date", "/api/v1/admin/schedule").authenticated();
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/admin/**").hasAnyRole("ADMIN", "AUDITOR");
                    auth.requestMatchers("/api/v1/admin/**").hasRole("ADMIN");
                    auth.requestMatchers("/actuator/**").hasRole("ADMIN");
                    auth.requestMatchers("/api/**").authenticated();
                    auth.anyRequest().permitAll();
                })
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problem(res, mapper, HttpStatus.UNAUTHORIZED,
                                "UNAUTHENTICATED", "Please sign in to continue", req))
                        .accessDeniedHandler((req, res, ex) -> problem(res, mapper, HttpStatus.FORBIDDEN,
                                ex.getClass().getSimpleName().contains("Csrf") ? "CSRF_REJECTED" : "FORBIDDEN",
                                ex.getClass().getSimpleName().contains("Csrf")
                                        ? "Security token missing or expired. Reload the page and try again."
                                        : "You do not have permission to do this", req)));
        if (docs) {
            http.addFilterBefore(new DocsCspFilter(), BasicAuthenticationFilter.class);
        }
        return http.build();
    }

    static void problem(HttpServletResponse res, ObjectMapper mapper, HttpStatus status, String code, String detail,
                        HttpServletRequest req) throws IOException {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(status.getReasonPhrase());
        pd.setType(URI.create("https://sanchay-los/errors/" + code.toLowerCase().replace('_', '-')));
        pd.setProperty("code", code);
        pd.setProperty("traceId", req.getAttribute(TraceIdFilter.ATTRIBUTE));
        pd.setInstance(URI.create(req.getRequestURI()));
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(), pd);
    }

    /**
     * SPA CSRF handling from the Spring Security reference: BREACH-protected tokens when rendered,
     * raw token accepted from the X-XSRF-TOKEN header (read from the XSRF-TOKEN cookie by the SPA).
     */
    static final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {
        private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
        private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
            this.xor.handle(request, response, csrfToken);
            csrfToken.get();
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
            String header = request.getHeader(csrfToken.getHeaderName());
            return (StringUtils.hasText(header) ? this.plain : this.xor).resolveCsrfTokenValue(request, csrfToken);
        }
    }

    /** Forces the deferred CSRF token to load so the XSRF-TOKEN cookie is always set. */
    static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (token != null) {
                token.getToken();
            }
            chain.doFilter(request, response);
        }
    }

    /** Relaxed CSP for the API docs only (non-prod). */
    static final class DocsCspFilter extends OncePerRequestFilter {
        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            return !request.getRequestURI().startsWith("/swagger-ui");
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            chain.doFilter(request, new jakarta.servlet.http.HttpServletResponseWrapper(response) {
                @Override
                public void setHeader(String name, String value) {
                    super.setHeader(name, "Content-Security-Policy".equalsIgnoreCase(name) ? CSP_DOCS : value);
                }

                @Override
                public void addHeader(String name, String value) {
                    super.addHeader(name, "Content-Security-Policy".equalsIgnoreCase(name) ? CSP_DOCS : value);
                }
            });
        }
    }
}
