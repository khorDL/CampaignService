package com.example.campaign.shared;

import java.io.IOException;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.example.campaign.campaign.TenantRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10) // after CorrelationIdFilter
public class TenantFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Tenant-Id";
    public static final String MDC_KEY = "tenantId";

    private final TenantRepository tenantRepository;

    public TenantFilter(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/actuator") || path.startsWith("/provider/") || path.equals("/error");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String raw = request.getHeader(HEADER);
        if (raw == null || raw.isBlank()) {
            reject(response, HttpStatus.UNAUTHORIZED, "Missing " + HEADER + " header");
            return;
        }

        TenantId tenantId;
        try {
            tenantId = TenantId.of(raw);
        } catch (IllegalArgumentException e) {
            reject(response, HttpStatus.BAD_REQUEST, HEADER + " must be a UUID");
            return;
        }

        if (!tenantRepository.existsById(tenantId.value())) {
            reject(response, HttpStatus.UNAUTHORIZED, "Unknown tenant");
            return;
        }

        TenantContext.set(tenantId);
        MDC.put(MDC_KEY, tenantId.value().toString());
        try {
            chain.doFilter(request, response);
        } finally {
            // Threads are reused: without this the NEXT request on this thread would run as this tenant.
            TenantContext.clear();
            MDC.remove(MDC_KEY);
        }
    }

    private void reject(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
                "{\"status\":" + status.value() + ",\"error\":\"" + message + "\"}");
    }
}
