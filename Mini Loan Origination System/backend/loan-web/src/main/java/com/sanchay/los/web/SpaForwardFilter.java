package com.sanchay.los.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Client-side routes (e.g. /applications/42) are served index.html so a browser refresh works.
 * API, actuator, docs and static files (anything with a dot) are left alone.
 */
@Component
public class SpaForwardFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !"GET".equals(request.getMethod()) || uri.equals("/") || uri.startsWith("/api/")
                || uri.startsWith("/actuator") || uri.startsWith("/swagger-ui") || uri.startsWith("/v3/")
                || uri.startsWith("/assets/") || uri.lastIndexOf('.') > uri.lastIndexOf('/') || uri.equals("/error");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        request.getRequestDispatcher("/index.html").forward(request, response);
    }
}
