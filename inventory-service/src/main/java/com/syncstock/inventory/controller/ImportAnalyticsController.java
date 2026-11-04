package com.syncstock.inventory.controller;

import com.syncstock.inventory.dto.ImportAnalyticsSnapshot;
import com.syncstock.inventory.service.ImportAnalyticsSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory/analytics/import-snapshot")
@RequiredArgsConstructor
public class ImportAnalyticsController {
    private final ImportAnalyticsSnapshotService service;

    @GetMapping
    @PreAuthorize("hasAuthority('Admin')")
    public ImportAnalyticsSnapshot snapshot() {
        return service.snapshot();
    }
}
