package com.syncstock.supplier.service;

import com.syncstock.supplier.client.InventoryAnalyticsClient;
import com.syncstock.supplier.dto.InventoryHistoryDto;
import com.syncstock.supplier.dto.SupplierUpsertRequest;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final InventoryAnalyticsClient inventoryAnalyticsClient;
    private final SupplierAnalyticsUpdater supplierAnalyticsUpdater;

    @Transactional(readOnly = true)
    public List<SupplierInfo> getAll(String search) {
        if (search == null || search.trim().isBlank()) {
            return supplierRepository.findAllByOrderByNameAsc();
        }
        return supplierRepository.searchSuppliers(search.trim());
    }

    @Transactional(readOnly = true)
    public SupplierInfo getById(Integer id) {
        return supplierRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhà cung cấp."));
    }

    @Transactional
    public SupplierInfo create(SupplierUpsertRequest request) {
        String trimmedName = request.getName().trim();

        if (supplierRepository.existsByNameIgnoreCase(trimmedName)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên nhà cung cấp đã tồn tại.");
        }

        SupplierInfo supplier = SupplierInfo.builder()
                .name(trimmedName)
                .contactPerson(normalizeField(request.getContactPerson()))
                .phone(request.getPhone().trim())
                .email(normalizeField(request.getEmail()))
                .address(normalizeField(request.getAddress()))
                .isActive(request.getIsActive() != null ? request.getIsActive() : true)
                .createdAt(LocalDateTime.now())
                .totalTransactions(0)
                .totalImportValue(BigDecimal.ZERO)
                .reliabilityScore(new BigDecimal("50.00"))
                .lastTransactionAt(null)
                .build();

        SupplierInfo saved = supplierRepository.save(supplier);
        log.info("Created supplier #{} - {}", saved.getId(), saved.getName());
        return saved;
    }

    @Transactional
    public SupplierInfo update(Integer id, SupplierUpsertRequest request) {
        SupplierInfo supplier = supplierRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhà cung cấp."));

        String trimmedName = request.getName().trim();
        if (supplierRepository.existsByNameIgnoreCaseAndIdNot(trimmedName, id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên nhà cung cấp đã tồn tại.");
        }

        supplier.setName(trimmedName);
        supplier.setContactPerson(normalizeField(request.getContactPerson()));
        supplier.setPhone(request.getPhone().trim());
        supplier.setEmail(normalizeField(request.getEmail()));
        supplier.setAddress(normalizeField(request.getAddress()));
        supplier.setIsActive(request.getIsActive() != null ? request.getIsActive() : true);

        SupplierInfo updated = supplierRepository.save(supplier);
        log.info("Updated supplier #{} - {}", updated.getId(), updated.getName());
        return updated;
    }

    @Transactional
    public void delete(Integer id) {
        SupplierInfo supplier = supplierRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhà cung cấp."));

        supplierRepository.delete(supplier);
        log.info("Deleted supplier #{} - {}", id, supplier.getName());
    }

    public List<SupplierInfo> getAnalytics(int limit, String bearerToken) {
        int safeLimit = Math.clamp(limit, 1, 5000);
        // Thực hiện HTTP call NGOÀI @Transactional để không giữ DB connection
        List<InventoryHistoryDto> history = inventoryAnalyticsClient.getHistory(safeLimit, bearerToken);

        List<InventoryHistoryDto> importTransactions = history.stream()
                .filter(item -> isImport(item) && item.getSupplierId() != null)
                .toList();

        return supplierAnalyticsUpdater.recomputeAndPersist(importTransactions);
    }

    private boolean isImport(InventoryHistoryDto item) {
        String type = item.getType();
        if (type == null || type.isBlank()) {
            type = item.getTransactionType();
        }
        return type != null && type.toUpperCase().contains("IMPORT");
    }

    private String normalizeField(String value) {
        if (value == null || value.trim().isBlank()) {
            return null;
        }
        return value.trim();
    }
}
