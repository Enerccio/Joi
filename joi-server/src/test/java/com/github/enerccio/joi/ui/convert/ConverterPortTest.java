package com.github.enerccio.joi.ui.convert;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletMapping;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/** The converter page is on its own port only, and nothing else of Joi is on that port. */
class ConverterPortTest {

    private static HttpServletRequest request(int port, String servlet, String method, String uri, String query) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setHttpServletMapping(new MockHttpServletMapping("", "/*", servlet, null));
        request.setLocalPort(port);
        request.setQueryString(query);
        return request;
    }

    /** What the filter does: "pass", or the status and the address it sends the browser to. */
    private static String filter(int converterPort, HttpServletRequest request) throws Exception {
        ConverterPortFilter filter = new ConverterPortFilter();
        ReflectionTestUtils.setField(filter, "port", converterPort);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return chain.getRequest() != null ? "pass" : response.getStatus() + " " + response.getHeader("Location");
    }

    @Test
    void theApiAndTheLoginOfClientsAreNotOnThePort() throws Exception {
        assertThat(filter(8092, request(8092, "JoiApiServlet", "GET", "/api/v1", null))).isEqualTo("404 null");
        assertThat(filter(8092, request(8092, "OAuthServlet", "POST", "/oauth/token", null))).isEqualTo("404 null");
        assertThat(filter(8092, request(8092, "HealthServlet", "GET", "/health", null))).isEqualTo("pass");
        assertThat(filter(8092, request(8092, "JoiServlet", "GET", "/", null))).isEqualTo("302 convert");
        assertThat(filter(8092, request(8092, "JoiServlet", "GET", "/", "v-r=init&location=convert"))).isEqualTo("pass");
        assertThat(filter(8092, request(8092, "JoiServlet", "POST", "/", "v-r=uidl"))).isEqualTo("pass");
        assertThat(filter(8092, request(8080, "JoiApiServlet", "GET", "/api/v1", null))).isEqualTo("pass");
        assertThat(filter(8092, request(8080, "JoiServlet", "GET", "/", null))).isEqualTo("pass");
        assertThat(filter(0, request(8080, "JoiServlet", "GET", "/", null))).isEqualTo("pass");
    }

    @Test
    void eachPortHasItsPages() {
        assertThat(ConverterPortGuard.allowed(true, 8092, 8092)).isTrue();
        assertThat(ConverterPortGuard.allowed(false, 8092, 8092)).isFalse();
        assertThat(ConverterPortGuard.allowed(true, 8092, 8080)).isFalse();
        assertThat(ConverterPortGuard.allowed(false, 8092, 8080)).isTrue();
        // no port: no page
        assertThat(ConverterPortGuard.allowed(true, 0, 8080)).isFalse();
        assertThat(ConverterPortGuard.allowed(false, 0, 8080)).isTrue();
        // a port that is not known
        assertThat(ConverterPortGuard.allowed(true, 8092, -1)).isFalse();
    }
}
