package com.syncstock.gateway.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorsConfigTest {

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://*.example.com", "null", "https://stock.example.com/path", "https://user@stock.example.com", "https://stock.example.com?query=1"})
    void rejectsNonExplicitOrigins(String origin) {
        assertThatThrownBy(() -> new CorsConfig(origin).validateCorsConfig())
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void forbiddenOriginCannotReachMutationEvenWithBearerAndCookie(String method) throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest(method, "/api/inventory/import");
        request.addHeader("Origin", "https://evil.example.com");
        request.addHeader("Authorization", "Bearer test-only-token");
        request.setCookies(new jakarta.servlet.http.Cookie("access_token", "test-only-token"));
        request.setContentType("application/json");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        var chain = new org.springframework.mock.web.MockFilterChain();
        new CorsConfig("https://stock.example.com").corsFilterRegistrationBean().getFilter()
                .doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void forbiddenOriginPreflightIsRejected() throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("OPTIONS", "/api/auth/logout");
        request.addHeader("Origin", "https://evil.example.com");
        request.addHeader("Access-Control-Request-Method", "POST");
        request.addHeader("Access-Control-Request-Headers", "Authorization,Content-Type");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        var chain = new org.springframework.mock.web.MockFilterChain();
        new CorsConfig("https://stock.example.com").corsFilterRegistrationBean().getFilter()
                .doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(chain.getRequest()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/login", "/api/auth/logout", "/api/inventory/import"})
    void allowedOriginReachesEndpointWithBearerAndWithoutCredentialedCors(String path) throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("POST", path);
        request.addHeader("Origin", "https://stock.example.com");
        request.addHeader("Authorization", "Bearer test-only-token");
        request.setContentType("application/json");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        var chain = new org.springframework.mock.web.MockFilterChain();
        new CorsConfig("https://stock.example.com").corsFilterRegistrationBean().getFilter()
                .doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer test-only-token");
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("https://stock.example.com");
        assertThat(response.getHeader("Access-Control-Allow-Credentials")).isNull();
    }

    @Test
    void allowedPreflightPreservesBearerAndIdempotencyHeaders() throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("OPTIONS", "/api/inventory/import");
        request.addHeader("Origin", "https://stock.example.com");
        request.addHeader("Access-Control-Request-Method", "POST");
        request.addHeader("Access-Control-Request-Headers", "Authorization,Content-Type,Idempotency-Key");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        new CorsConfig("https://stock.example.com").corsFilterRegistrationBean().getFilter()
                .doFilter(request, response, new org.springframework.mock.web.MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Access-Control-Allow-Headers"))
                .contains("Authorization", "Content-Type", "Idempotency-Key");
        assertThat(response.getHeader("Access-Control-Allow-Credentials")).isNull();
    }

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(CorsConfig.class);

    @Test
    @DisplayName("Cấu hình origins hợp lệ - phân tách chính xác và tạo bean CorsFilter với highest precedence")
    void validOrigins_ShouldSucceed() {
        CorsConfig corsConfig = new CorsConfig("http://localhost:5173, http://127.0.0.1:5173, http://localhost:4173");
        corsConfig.validateCorsConfig();

        List<String> origins = corsConfig.resolveOrigins();
        assertThat(origins).containsExactly(
                "http://localhost:5173",
                "http://127.0.0.1:5173",
                "http://localhost:4173"
        );

        FilterRegistrationBean<CorsFilter> filterBean = corsConfig.corsFilterRegistrationBean();
        assertThat(filterBean).isNotNull();
        assertThat(filterBean.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
        assertThat(filterBean.getFilter()).isNotNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t\n", ",,,", " , ,  , "})
    @DisplayName("Cấu hình origins rỗng hoặc không hợp lệ - ném IllegalStateException ngay khi khởi tạo")
    void emptyOrInvalidOrigins_ShouldThrowIllegalStateException(String invalidOrigin) {
        CorsConfig corsConfig = new CorsConfig(invalidOrigin);

        assertThatThrownBy(corsConfig::validateCorsConfig)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CORS allowed origins configuration cannot be empty");

        assertThatThrownBy(corsConfig::corsFilterRegistrationBean)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CORS allowed origins configuration cannot be empty");
    }

    @Test
    @DisplayName("Spring Context - fail fast khi thuộc tính cors.allowed-origins bị cấu hình rỗng")
    void springContext_WhenAllowedOriginsEmpty_ShouldFailStartup() {
        contextRunner
                .withPropertyValues("cors.allowed-origins=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("CORS allowed origins configuration cannot be empty");
                });
    }

    @Test
    @DisplayName("Spring Context - khởi động thành công khi có allowed origins mặc định")
    void springContext_WhenDefaultOrigins_ShouldStartSuccessfully() {
        contextRunner
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(CorsConfig.class);
                    assertThat(context).hasSingleBean(FilterRegistrationBean.class);
                });
    }
}

