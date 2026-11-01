package com.syncstock.supplier.controller;

import com.syncstock.common.security.JwtAuthenticationFilter;
import com.syncstock.supplier.config.SecurityConfig;
import com.syncstock.supplier.service.AnalyticsRebuildService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalyticsRebuildController.class)
@Import(SecurityConfig.class)
class AnalyticsRebuildControllerTest {
    @Autowired MockMvc mvc;
    @MockBean AnalyticsRebuildService service;
    @MockBean JwtAuthenticationFilter filter;

    @BeforeEach
    void filterChain() throws Exception {
        doAnswer(i -> {
            ((FilterChain) i.getArgument(2)).doFilter(i.getArgument(0), i.getArgument(1));
            return null;
        }).when(filter).doFilter(any(), any(), any());
    }

    @Test
    void anonymousCannotRebuild() throws Exception {
        mvc.perform(post("/api/supplier/analytics/rebuild?writesPaused=true")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(authorities = "ThuKho")
    void warehouseRoleCannotRebuildOrReconcile() throws Exception {
        mvc.perform(post("/api/supplier/analytics/rebuild?writesPaused=true")).andExpect(status().isForbidden());
        mvc.perform(post("/api/supplier/analytics/reconcile?writesPaused=true")).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(authorities = "Admin")
    void adminPassesTokenAndPauseAcknowledgement() throws Exception {
        mvc.perform(post("/api/supplier/analytics/rebuild?writesPaused=true")
                .header("Authorization", "Bearer test-token")).andExpect(status().isOk());
        verify(service).rebuild("Bearer test-token", true);
        mvc.perform(post("/api/supplier/analytics/reconcile")).andExpect(status().isOk());
        verify(service).reconcile(null, false);
    }
}
