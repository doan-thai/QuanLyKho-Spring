package com.syncstock.inventory.controller;

import com.syncstock.common.security.JwtAuthenticationFilter;
import com.syncstock.inventory.config.SecurityConfig;
import com.syncstock.inventory.service.ImportAnalyticsSnapshotService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ImportAnalyticsController.class)
@Import(SecurityConfig.class)
class ImportAnalyticsControllerTest {
    @Autowired MockMvc mvc;
    @MockBean ImportAnalyticsSnapshotService service;
    @MockBean JwtAuthenticationFilter filter;

    @BeforeEach
    void filterChain() throws Exception {
        doAnswer(i -> {
            ((FilterChain) i.getArgument(2)).doFilter(i.getArgument(0), i.getArgument(1));
            return null;
        }).when(filter).doFilter(any(), any(), any());
    }

    @Test
    void anonymousCannotReadSnapshot() throws Exception {
        mvc.perform(get("/api/inventory/analytics/import-snapshot")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(authorities = "KeToan")
    void nonAdminCannotReadSnapshot() throws Exception {
        mvc.perform(get("/api/inventory/analytics/import-snapshot")).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(authorities = "Admin")
    void adminCanReadSnapshot() throws Exception {
        mvc.perform(get("/api/inventory/analytics/import-snapshot")).andExpect(status().isOk());
        verify(service).snapshot();
    }
}
