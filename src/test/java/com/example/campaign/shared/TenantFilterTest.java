package com.example.campaign.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.example.campaign.campaign.TenantRepository;

import jakarta.servlet.FilterChain;

class TenantFilterTest {

    private static final UUID ACME = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private TenantRepository tenantRepository;
    private TenantFilter filter;
    private MockHttpServletResponse response;

    // What the rest of the app would see while the request runs.
    private final AtomicReference<TenantId> tenantSeenInChain = new AtomicReference<>();
    private final AtomicReference<String> mdcSeenInChain = new AtomicReference<>();
    private boolean chainCalled;

    private final FilterChain chain = (req, res) -> {
        chainCalled = true;
        tenantSeenInChain.set(TenantContext.getOrNull());
        mdcSeenInChain.set(MDC.get(TenantFilter.MDC_KEY));
    };

    @BeforeEach
    void setUp() {
        tenantRepository = mock(TenantRepository.class);
        when(tenantRepository.existsById(ACME)).thenReturn(true); // any other id -> false (Mockito default)
        filter = new TenantFilter(tenantRepository);
        response = new MockHttpServletResponse();
        chainCalled = false;
    }

    @Test
    void validTenant_isAvailableDuringRequest_andClearedAfter() throws Exception {
        filter.doFilter(request("/campaigns", ACME.toString()), response, chain);

        assertTrue(chainCalled);
        assertEquals(new TenantId(ACME), tenantSeenInChain.get());
        assertEquals(ACME.toString(), mdcSeenInChain.get());
        // The important part: nothing leaks to the next request on this thread.
        assertNull(TenantContext.getOrNull());
        assertNull(MDC.get(TenantFilter.MDC_KEY));
    }

    @Test
    void contextIsCleared_evenWhenRequestThrows() {
        FilterChain exploding = (req, res) -> { throw new RuntimeException("boom"); };

        try {
            filter.doFilter(request("/campaigns", ACME.toString()), response, exploding);
        } catch (Exception expected) {
            // ignored: we only care about cleanup
        }

        assertNull(TenantContext.getOrNull());
    }

    @Test
    void missingHeader_is401() throws Exception {
        filter.doFilter(request("/campaigns", null), response, chain);

        assertEquals(401, response.getStatus());
        assertFalse(chainCalled);
    }

    @Test
    void malformedHeader_is400() throws Exception {
        filter.doFilter(request("/campaigns", "not-a-uuid"), response, chain);

        assertEquals(400, response.getStatus());
        assertFalse(chainCalled);
    }

    @Test
    void unknownTenant_is401() throws Exception {
        filter.doFilter(request("/campaigns", UUID.randomUUID().toString()), response, chain);

        assertEquals(401, response.getStatus());
        assertFalse(chainCalled);
    }

    @Test
    void actuatorAndProvider_doNotNeedTenant() throws Exception {
        filter.doFilter(request("/actuator/health", null), response, chain);
        assertTrue(chainCalled);

        chainCalled = false;
        filter.doFilter(request("/provider/sms/send", null), new MockHttpServletResponse(), chain);
        assertTrue(chainCalled);
    }

    private static MockHttpServletRequest request(String path, String tenantHeader) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", path);
        if (tenantHeader != null) {
            req.addHeader(TenantFilter.HEADER, tenantHeader);
        }
        return req;
    }
}
