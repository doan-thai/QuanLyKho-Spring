package com.syncstock.report.config;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BearerForwardingTest {
    @AfterEach void cleanup() { RequestContextHolder.resetRequestAttributes(); }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void forwardsOnlyExplicitHeaderAndNeverConvertsCookie(boolean bearer) {
        var request = new MockHttpServletRequest();
        request.setCookies(new Cookie("access_token", "cookie-only-token"));
        if (bearer) request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer explicit-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var builder = new RestClientConfig().restClientBuilder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var expected = server.expect(requestTo("http://inventory/api/inventory/stock"))
                .andExpect(headerDoesNotExist(HttpHeaders.COOKIE));
        if (bearer) expected.andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer explicit-token"));
        else expected.andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION));
        expected.andRespond(withSuccess());
        builder.build().get().uri("http://inventory/api/inventory/stock").retrieve().toBodilessEntity();
        server.verify();
    }

    @Test void preservesExplicitOutgoingAuthorization() {
        var request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer user-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var builder = new RestClientConfig().restClientBuilder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://upstream/resource"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer upstream-token")).andRespond(withSuccess());
        builder.build().get().uri("http://upstream/resource").header(HttpHeaders.AUTHORIZATION, "Bearer upstream-token")
                .retrieve().toBodilessEntity();
        server.verify();
    }
}
