package com.syncstock.inventory.controller;

import com.syncstock.inventory.dto.ExportRequest;
import com.syncstock.inventory.dto.ImportRequest;
import com.syncstock.inventory.dto.PagedResult;
import com.syncstock.inventory.dto.ReceiptResponse;
import com.syncstock.inventory.dto.StockItemResponse;
import com.syncstock.inventory.dto.StockTransactionResponse;
import com.syncstock.inventory.service.InventoryService;
import jakarta.validation.Valid;
import com.syncstock.common.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @GetMapping("/stock")
    public ResponseEntity<PagedResult<StockItemResponse>> getStock(
            @RequestParam(defaultValue = "1") int pageNumber,
            @RequestParam(defaultValue = "100") int pageSize
    ) {
        PagedResult<StockItemResponse> stock = inventoryService.getStockOverview(pageNumber, pageSize);
        return ResponseEntity.ok(stock);
    }

    @GetMapping("/history")
    public ResponseEntity<PagedResult<StockTransactionResponse>> getHistory(
            @RequestParam(defaultValue = "1") int pageNumber,
            @RequestParam(defaultValue = "200") int limit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(required = false) String type
    ) {
        PagedResult<StockTransactionResponse> history = inventoryService.getTransactionHistory(pageNumber, limit, from, to, type);
        return ResponseEntity.ok(history);
    }

    @PostMapping("/import")
    @PreAuthorize("hasAnyAuthority('Admin', 'ThuKho')")
    public ResponseEntity<ReceiptResponse> importStock(@Valid @RequestBody ImportRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (key == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu header Idempotency-Key");
        ReceiptResponse response = inventoryService.importStock(request, principal == null ? null : principal.getUserId(), key);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/export")
    @PreAuthorize("hasAnyAuthority('Admin', 'ThuKho')")
    public ResponseEntity<ReceiptResponse> exportStock(@Valid @RequestBody ExportRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (key == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu header Idempotency-Key");
        ReceiptResponse response = inventoryService.exportStock(request, principal == null ? null : principal.getUserId(), key);
        return ResponseEntity.ok(response);
    }
}
