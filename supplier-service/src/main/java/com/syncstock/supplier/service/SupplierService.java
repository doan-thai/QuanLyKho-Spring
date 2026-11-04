package com.syncstock.supplier.service;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.common.dto.PagedResult;
import com.syncstock.supplier.dto.SupplierAnalyticsDto;
import com.syncstock.supplier.dto.SupplierUpsertRequest;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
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

    @Transactional(readOnly = true)
    public PagedResult<SupplierInfo> getAll(String search, int pageNumber, int pageSize) {
        int safePage = Math.max(1, pageNumber);
        int safeSize = Math.clamp(pageSize, 1, 500);
        Pageable pageable = PageRequest.of(safePage - 1, safeSize);

        Page<SupplierInfo> page;
        if (search == null || search.trim().isBlank()) {
            page = supplierRepository.findAllByOrderByNameAsc(pageable);
        } else {
            page = supplierRepository.searchSuppliers(search.trim(), pageable);
        }

        return PagedResult.<SupplierInfo>builder()
                .totalRecords(page.getTotalElements())
                .pageNumber(safePage)
                .pageSize(safeSize)
                .totalPages(page.getTotalPages())
                .data(page.getContent())
                .build();
    }

    @Transactional(readOnly = true)
    public List<SupplierInfo> getAll(String search) {
        return getAll(search, 1, 500).getData();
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
                .createdAt(BusinessTime.now())
                .totalTransactions(0)
                .totalImportValue(BigDecimal.ZERO)
                .reliabilityScore(Boolean.FALSE.equals(request.getIsActive())
                        ? new BigDecimal("25.00")
                        : new BigDecimal("50.00"))
                .lastTransactionAt(null)
                .build();

        SupplierInfo saved = supplierRepository.save(supplier);
        log.info("Created supplier #{} - {}", saved.getId(), saved.getName());
        return saved;
    }

    @Transactional
    public SupplierInfo update(Integer id, SupplierUpsertRequest request) {
        SupplierInfo supplier = getById(id);
        String trimmedName = request.getName().trim();

        if (supplierRepository.existsByNameIgnoreCaseAndIdNot(trimmedName, id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên nhà cung cấp đã tồn tại ở bản ghi khác.");
        }

        supplier.setName(trimmedName);
        supplier.setContactPerson(normalizeField(request.getContactPerson()));
        supplier.setPhone(request.getPhone().trim());
        supplier.setEmail(normalizeField(request.getEmail()));
        supplier.setAddress(normalizeField(request.getAddress()));

        if (request.getIsActive() != null) {
            supplier.setIsActive(request.getIsActive());
        }

        SupplierInfo updated = supplierRepository.save(supplier);
        log.info("Updated supplier #{} - {}", updated.getId(), updated.getName());
        return updated;
    }

    @Transactional
    public void delete(Integer id) {
        SupplierInfo supplier = getById(id);
        supplierRepository.delete(supplier);
        log.info("Deleted supplier #{} - {}", id, supplier.getName());
    }

    /** limit is retained for compatibility; totals cover all processed receipts. */
    @Transactional(readOnly = true)
    public List<SupplierAnalyticsDto> getAnalytics(int limit, String bearerToken) {
        LocalDateTime asOf = BusinessTime.now();
        return supplierRepository.findAllByOrderByNameAsc().stream()
                .map(supplier -> SupplierAnalyticsDto.builder()
                        .id(supplier.getId()).name(supplier.getName())
                        .contactPerson(supplier.getContactPerson()).phone(supplier.getPhone())
                        .email(supplier.getEmail()).address(supplier.getAddress())
                        .isActive(supplier.getIsActive()).createdAt(supplier.getCreatedAt())
                        .totalTransactions(supplier.getTotalTransactions())
                        .totalImportValue(supplier.getTotalImportValue())
                        .lastTransactionAt(supplier.getLastTransactionAt())
                        .reliabilityScore(ReliabilityScore.calculate(supplier.getIsActive(),
                                supplier.getTotalTransactions(), supplier.getTotalImportValue(),
                                supplier.getLastTransactionAt(), asOf))
                        .build())
                .toList();
    }

    private String normalizeField(String value) {
        if (value == null || value.trim().isBlank()) {
            return null;
        }
        return value.trim();
    }
}
