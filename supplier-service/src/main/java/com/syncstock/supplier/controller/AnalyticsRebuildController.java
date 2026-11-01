package com.syncstock.supplier.controller;

import com.syncstock.supplier.service.AnalyticsRebuildService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/supplier/analytics")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Admin')")
public class AnalyticsRebuildController {
    private final AnalyticsRebuildService service;

    @PostMapping("/reconcile")
    public AnalyticsRebuildService.Result reconcile(@RequestParam(defaultValue = "false") boolean writesPaused,
                                                    HttpServletRequest request) {
        return service.reconcile(request.getHeader(HttpHeaders.AUTHORIZATION), writesPaused);
    }

    @PostMapping("/rebuild")
    public AnalyticsRebuildService.Result rebuild(@RequestParam(defaultValue = "false") boolean writesPaused,
                                                  HttpServletRequest request) {
        return service.rebuild(request.getHeader(HttpHeaders.AUTHORIZATION), writesPaused);
    }
}
